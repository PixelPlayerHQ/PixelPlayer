#include "remote_decoder.h"

#include <pthread.h>

#include <algorithm>

namespace pixelplayer {

namespace {

/** More than the worker takes at once, so that it does not have to come back for the rest. */
constexpr int kRingSeconds = 4;
/** Decoded before a song may start. What follows is usually faster than the music. */
constexpr double kReadySeconds = 0.3;

}  // namespace

RemoteDecoder::RemoteDecoder(std::shared_ptr<RemoteFile> file, int64_t startMs, Semaphore& wake)
    : file_(std::move(file)), wake_(wake), reader_(file_), seekMs_(startMs), thread_([this] { run(); }) {}

RemoteDecoder::~RemoteDecoder() {
  {
    const std::lock_guard<std::mutex> lock(mutex_);
    isClosing_ = true;
    reader_.interrupt();
  }
  changed_.notify_all();
  thread_.join();
}

RemoteDecoder::State RemoteDecoder::state() {
  const std::lock_guard<std::mutex> lock(mutex_);
  if (state_ == State::kPending) isAwaited_ = true;
  return state_;
}

void RemoteDecoder::seek(int64_t ms) {
  {
    const std::lock_guard<std::mutex> lock(mutex_);
    seekMs_ = ms;
    if (state_ == State::kFailed) return;
    // While it still opens the song, the thread comes to the new place by itself.
    if (ring_) reader_.interrupt();
    state_ = State::kPending;
    borrowed_ = 0;
  }
  changed_.notify_all();
}

ReadResult RemoteDecoder::read(Span& span) {
  const std::lock_guard<std::mutex> lock(mutex_);
  span = {};
  if (state_ != State::kReady) return state_ == State::kFailed ? ReadResult::kFailed : ReadResult::kPending;
  if (borrowed_ > 0) {
    ring_->consume(borrowed_);
    borrowed_ = 0;
    if (ring_->readable() < ring_->capacity() / 2) changed_.notify_all();
  }
  borrowed_ = ring_->capacity();
  const float* samples = ring_->peek(borrowed_);
  if (borrowed_ > 0) {
    span = {samples, static_cast<int>(borrowed_)};
    return ReadResult::kSamples;
  }
  if (isBroken_) return ReadResult::kFailed;
  if (isEnded_) return ReadResult::kEnd;
  isAwaited_ = true;
  return ReadResult::kPending;
}

// The thread.

bool RemoteDecoder::open() {
  decoder_ = std::make_unique<Decoder>();
  std::string error = decoder_->open(reader_);
  const std::lock_guard<std::mutex> lock(mutex_);
  if (isClosing_) return false;
  if (!error.empty()) {
    const RemoteFile::State state = file_->state();
    error_ = state.failure == RemoteFile::kNetwork ? errorText(state.error) : state.failure == RemoteFile::kRefused ? "the server does not send it" : error;
    state_ = State::kFailed;
    wake_.signal();
    return false;
  }
  ring_ = std::make_unique<FrameRing>(static_cast<size_t>(decoder_->rate()) * kRingSeconds);
  return true;
}

/** False when something else is to be done than to go on decoding. */
bool RemoteDecoder::store(Span span) {
  std::unique_lock<std::mutex> lock(mutex_);
  while (span.frames > 0) {
    if (isClosing_ || seekMs_ >= 0) return false;
    const auto written = static_cast<int>(ring_->write(span.samples, static_cast<size_t>(span.frames)));
    span = {span.samples + written * 2, span.frames - written};
    if (state_ == State::kPending && static_cast<double>(ring_->readable()) >= decoder_->rate() * kReadySeconds) state_ = State::kReady;
    if (isAwaited_ && state_ == State::kReady) {
      isAwaited_ = false;
      wake_.signal();
    }
    if (span.frames > 0) {
      changed_.wait(lock, [this] { return isClosing_ || seekMs_ >= 0 || ring_->readable() < ring_->capacity() / 2; });
    }
  }
  return true;
}

void RemoteDecoder::run() {
  pthread_setname_np("PixelPlayer stream");
  pthread_set_qos_class_self_np(QOS_CLASS_USER_INITIATED, 0);
  if (!open()) return;
  bool isFresh = true;
  for (;;) {
    int64_t target = -1;
    {
      const std::lock_guard<std::mutex> lock(mutex_);
      if (isClosing_) return;
      if (seekMs_ >= 0) {
        target = std::exchange(seekMs_, -1);
        reader_.resume();
        ring_ = std::make_unique<FrameRing>(ring_->capacity());
        isEnded_ = isBroken_ = false;
      }
    }
    if (target >= 0) {
      const int64_t duration = decoder_->durationMs();
      if (duration > 0) target = std::min(target, duration);
      if (target > 0 || !isFresh) decoder_->seek(target * decoder_->rate() / 1000);
      isFresh = false;
      startMs_ = target;
      if (reader_.isInterrupted()) continue;
    }
    const Span span = decoder_->read();
    if (span.frames > 0) {
      store(span);
      continue;
    }
    std::unique_lock<std::mutex> lock(mutex_);
    if (isClosing_) return;
    if (seekMs_ >= 0) continue;
    // FFmpeg takes a failed read for the end of the song.
    isBroken_ = file_->state().status == RemoteFile::kFailed;
    isEnded_ = true;
    if (isBroken_) error_ = errorText(file_->state().error);
    state_ = State::kReady;
    isAwaited_ = false;
    wake_.signal();
    changed_.wait(lock, [this] { return isClosing_ || seekMs_ >= 0; });
  }
}

}  // namespace pixelplayer
