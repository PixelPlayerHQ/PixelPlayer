#include "engine.h"

#include <pthread.h>
#include <time.h>

#include <cmath>
#include <utility>

namespace pixelplayer {

namespace {

constexpr int kRingSeconds = 5;
/** Decoded before a song starts, so that it does not run dry at once. */
constexpr double kPrimeSeconds = 0.2;
/** How long before it is needed the next song is opened. */
constexpr int kPreloadSeconds = 10;
constexpr int kRemotePreloadSeconds = 25;
/** What a song that ran dry waits for when it comes from a server, so that it does not stutter. */
constexpr double kRemoteRecoverySeconds = 1.5;
/** A resampled song without a follower waits this close to its end for one, to join it seamlessly. */
constexpr int kJoinSeconds = 1;
constexpr int kSliceFrames = 4096;
/** As in ReplayGainTags.kt: more is a mistake of a tagger or a server. */
constexpr double kPlausibleGainDb = 60;
/** A first sample this quiet does not click. */
constexpr float kInaudible = 1e-3f;
/** A device that does not ask for sound for so long is gone. */
constexpr int64_t kStuckNs = 3'000'000'000;
constexpr int kPositionBits = 44;
constexpr uint32_t kRequestMask = (1u << (64 - kPositionBits)) - 1;

int64_t nowNs() { return static_cast<int64_t>(clock_gettime_nsec_np(CLOCK_UPTIME_RAW)); }

/** What is no plausible ReplayGain counts as none. */
double linearGain(double gainDb) { return std::abs(gainDb) <= kPlausibleGainDb ? std::pow(10.0, gainDb / 20) : 1; }

void renderMixer(void* mixer, float* output, int frames) { static_cast<Mixer*>(mixer)->render(output, frames, nowNs()); }

/** Stands in for a device; Engine::render() asks for the sound. */
class OfflineOutput final : public Output {
 public:
  explicit OfflineOutput(int sampleRate) : sampleRate_(sampleRate) {}
  std::vector<Device> devices() override { return {{"offline", "Offline", true, sampleRate_}}; }
  bool open(const Device&, Render, void*) override { return true; }
  void close() override {}
  bool start() override { return true; }
  void stop() override {}
  int sampleRate() const override { return sampleRate_; }

 private:
  const int sampleRate_;
};

}  // namespace

Engine::Engine(std::unique_ptr<Output> output) : output_(std::move(output)), isOffline_(false) {
  output_->onChange([this] {
    isOutputChanged_.store(true, std::memory_order_release);
    wake_.signal();
  });
  worker_ = std::thread([this] { run(); });
}

Engine::Engine(int sampleRate) : output_(std::make_unique<OfflineOutput>(sampleRate)), isOffline_(true), rate_(sampleRate) {
  mixer_.configure(rate_);
  sendSettings();
}

void Engine::close() {
  if (isClosing_.exchange(true)) return;
  output_->onChange(nullptr);
  wake_.signal();
  if (worker_.joinable()) worker_.join();
  if (isRunning_) stopOutput();
  output_->close();
  const std::lock_guard<std::mutex> lock(eventMutex_);
  isClosed_ = true;
  eventAdded_.notify_all();
}

// Calls from any thread.

template <typename Change>
void Engine::request(Change change) {
  {
    const std::lock_guard<std::mutex> lock(requestMutex_);
    change(requests_);
    hasRequests_.store(true, std::memory_order_release);
  }
  wake_.signal();
}

/** positionMs() gives [ms] until the mixer has carried out the request with the number returned. */
uint32_t Engine::announcePosition(int64_t ms) {
  lastRequest_ = (lastRequest_ + 1) & kRequestMask;
  requestedPosition_.store(static_cast<uint64_t>(lastRequest_) << kPositionBits | static_cast<uint64_t>(ms), std::memory_order_release);
  return lastRequest_;
}

void Engine::play(Source source, int64_t startMs, bool isPaused) {
  startMs = std::max<int64_t>(0, startMs);
  request([&](Requests& requests) {
    requests.play = std::move(source);
    requests.startMs = startMs;
    requests.isStop = false;
    requests.seekMs.reset();
    requests.hasNext = true;
    requests.next.reset();
    requests.isPlaying = !isPaused;
    requests.number = announcePosition(startMs);
  });
}

void Engine::setNext(std::optional<Source> source) {
  request([&](Requests& requests) {
    requests.hasNext = true;
    requests.next = std::move(source);
  });
}

void Engine::setPlaying(bool isPlaying) {
  request([&](Requests& requests) { requests.isPlaying = isPlaying; });
}

void Engine::stop() {
  request([&](Requests& requests) {
    requests.play.reset();
    requests.isStop = true;
    requests.seekMs.reset();
    requests.hasNext = true;
    requests.next.reset();
    requests.isPlaying = false;
    requests.number = announcePosition(0);
  });
}

void Engine::seek(int64_t ms) {
  ms = std::max<int64_t>(0, ms);
  request([&](Requests& requests) {
    if (requests.isStop) return;
    (requests.play ? requests.startMs : requests.seekMs.emplace()) = ms;
    requests.number = announcePosition(ms);
  });
}

void Engine::update(const Settings& settings) {
  request([&](Requests& requests) { requests.settings = settings; });
}

void Engine::selectOutput(std::string deviceId) {
  request([&](Requests& requests) { requests.deviceId = std::move(deviceId); });
}

int64_t Engine::positionMs() const {
  const uint64_t requested = requestedPosition_.load(std::memory_order_acquire);
  const Mixer::Position position = mixer_.position(nowNs());
  if (position.request != requested >> kPositionBits) return static_cast<int64_t>(requested & ((uint64_t{1} << kPositionBits) - 1));
  return position.ms;
}

std::optional<Event> Engine::nextEvent(bool isWaiting) {
  std::unique_lock<std::mutex> lock(eventMutex_);
  if (isWaiting) eventAdded_.wait(lock, [this] { return isClosed_ || !events_.empty(); });
  if (isClosed_ || events_.empty()) return std::nullopt;
  Event event = std::move(events_.front());
  events_.pop_front();
  return event;
}

void Engine::render(float* output, int frames) {
  // In small steps, as a device would ask.
  constexpr int kStep = 512;
  for (int done = 0; done < frames; done += kStep) {
    const int count = std::min(frames - done, kStep);
    step();
    // Nobody listens in real time, so the music waits for the server instead of having gaps.
    while (canSend() && (opening_ || nextOpening_ || (current_ && current_->isPending) || (outgoing_ && outgoing_->isPending) ||
                         (next_ && next_->isPending))) {
      wake_.wait(100);
      step();
    }
    if (isRunning_) {
      // At time 0, so that every frame counts as heard.
      mixer_.render(output + done * 2, count, 0);
    } else {
      std::fill_n(output + done * 2, count * 2, 0.0f);
    }
  }
  step();
}

// The worker.

void Engine::run() {
  pthread_setname_np("PixelPlayer engine");
  pthread_set_qos_class_self_np(QOS_CLASS_USER_INITIATED, 0);
  knownDevices_ = output_->devices();
  const int sampleRate = targetDevice().sampleRate;
  if (sampleRate > 0) rate_ = sampleRate;
  mixer_.configure(rate_);
  sendSettings();
  while (!isClosing_.load(std::memory_order_acquire)) {
    step();
    wake_.wait(timeoutMs());
  }
}

int64_t Engine::timeoutMs() const {
  int64_t timeout = -1;
  if (!scheduled_.empty()) timeout = std::max<int64_t>(0, scheduled_.front().dueNs - nowNs()) / 1'000'000 + 1;
  if (!canSend()) timeout = timeout < 0 ? 500 : std::min<int64_t>(timeout, 500);
  return timeout;
}

void Engine::step() {
  handleMixerEvents();
  if (isOutputChanged_.exchange(false, std::memory_order_acq_rel)) refreshOutput();
  if (!isOffline_ && !canSend() && nowNs() - sentAtNs_ > kStuckNs) {
    openDevice_->id.clear();
    refreshOutput();
  }
  if (canSend()) {
    applyRequests();
    finishOpening();
    fill();
    if (endedAtNs_ && !nextSource_ && !hasRequests_.load(std::memory_order_acquire)) {
      const int64_t due = *endedAtNs_;
      endedAtNs_.reset();
      post({Event::kEnded}, due);
      setWantsPlaying(false, due);
    }
    updateOutput();
  }
  reportLoading();
  deliverEvents();
}

/** To the mixer, which carries it out in the next callback, or right here while none come. */
void Engine::send(MixerCommand command) {
  mixer_.send(command);
  sentAtNs_ = nowNs();
  if (!isRunning_) mixer_.applyCommands();
}

void Engine::handleMixerEvents() {
  while (const auto event = mixer_.nextEvent()) {
    Voice* voice = event->voice;
    switch (event->kind) {
      case MixerEvent::kStarted:
        if (voice->epoch != epoch_) break;
        if (voice != current_) outgoing_ = std::exchange(current_, voice);
        endedAtNs_.reset();
        if (voice == next_) {
          next_ = nullptr;
          nextSource_.reset();
        }
        if (!voice->isAnnounced) {
          voice->isAnnounced = true;
          post({Event::kStarted, voice->source.token, voice->durationMs}, event->audibleAtNs);
        }
        break;
      case MixerEvent::kEnded:
        if (voice->epoch != epoch_) break;
        current_ = nullptr;
        endedAtNs_ = event->audibleAtNs;
        break;
      case MixerEvent::kRetired:
        if (voice == outgoing_) outgoing_ = nullptr;
        freeVoice(voice);
        break;
    }
  }
}

void Engine::freeVoice(Voice* voice) {
  for (auto& owned : voices_) {
    if (owned.get() != voice) continue;
    std::swap(owned, voices_.back());
    voices_.pop_back();
    return;
  }
}

void Engine::applyRequests() {
  if (!hasRequests_.load(std::memory_order_acquire)) return;
  Requests requests;
  {
    const std::lock_guard<std::mutex> lock(requestMutex_);
    requests = std::exchange(requests_, {});
    hasRequests_.store(false, std::memory_order_release);
  }
  if (requests.settings) {
    settings_ = *requests.settings;
    sendSettings();
  }
  if (requests.deviceId) {
    selectedDevice_ = *requests.deviceId;
    refreshOutput();
  }
  if (requests.hasNext && !(requests.next == nextSource_)) {
    dropNext();
    nextSource_ = requests.next;
  }
  if (requests.number != 0) request_ = requests.number;
  // A pause comes before a jump and a start after it, so that no more than is meant to be heard is.
  if (requests.isPlaying == false) setWantsPlaying(false);
  if (requests.play) {
    applyPlay(*requests.play, requests.startMs);
  } else if (requests.isStop) {
    startVoice(nullptr);
  } else if (requests.seekMs) {
    if (current_) {
      jump(*requests.seekMs);
    } else if (opening_) {
      opening_->decoder->seek(*requests.seekMs);
    } else {
      send({MixerCommand::kAcknowledge, nullptr, request_});
    }
  }
  if (requests.isPlaying) setWantsPlaying(*requests.isPlaying && (current_ || endedAtNs_ || opening_));
}

void Engine::applyPlay(const Source& source, int64_t startMs) {
  if (source.remote) {
    silence();
    opening_ = Opening{source, std::make_unique<RemoteDecoder>(source.remote, startMs, wake_)};
    return;
  }
  auto decoder = std::make_unique<Decoder>();
  const std::string error = decoder->open(source.path.c_str(), source.durationMs);
  if (!error.empty()) {
    startVoice(nullptr);
    fail(source, error);
    return;
  }
  Voice* voice = makeVoice(source, std::move(decoder));
  if (startMs > 0) moveVoice(*voice, startMs);
  startVoice(voice);
}

/** Plays the song from a server once enough of it is there. */
void Engine::finishOpening() {
  if (!opening_) return;
  const RemoteDecoder::State state = opening_->decoder->state();
  if (state == RemoteDecoder::State::kPending) return;
  Opening opening = std::move(*opening_);
  opening_.reset();
  if (state == RemoteDecoder::State::kFailed) {
    startVoice(nullptr);
    fail(opening.source, opening.decoder->error());
    setWantsPlaying(false);
    return;
  }
  Voice* voice = makeVoice(opening.source, nullptr, std::move(opening.decoder));
  voice->isAnnounced = opening.isAnnounced;
  startVoice(voice);
}

void Engine::fail(const Source& source, std::string message) {
  Event event{Event::kFailed, source.token};
  event.message = std::move(message);
  post(std::move(event));
}

/** Replaces everything that plays or waits. Null leaves silence. */
void Engine::startVoice(Voice* voice) {
  dropNext();
  opening_.reset();
  epoch_++;
  current_ = voice;
  outgoing_ = nullptr;
  endedAtNs_.reset();
  if (!voice) {
    send({MixerCommand::kStop, nullptr, request_});
    return;
  }
  voice->epoch = epoch_;
  while (voice->ring.written() < static_cast<int64_t>(rate_ * kPrimeSeconds) && feed(*voice)) {
  }
  size_t first = 1;
  const float* sample = voice->ring.peek(first);
  voice->needsFadeIn = voice->startFrame > 0 || (first > 0 && std::max(std::abs(sample[0]), std::abs(sample[1])) > kInaudible);
  send({MixerCommand::kSwitch, voice, request_});
  wake_.signal();  // to fill the rest
}

/** The same without a word about the position: positionMs() goes on to give the one that was asked for. */
void Engine::silence() {
  dropNext();
  opening_.reset();
  epoch_++;
  current_ = outgoing_ = nullptr;
  endedAtNs_.reset();
  send({MixerCommand::kStop, nullptr, (request_ - 1) & kRequestMask});
}

/** Goes on with the current song at [ms]. */
void Engine::jump(int64_t ms) {
  if (current_->remote) {
    {
      // For a jump that nobody asked for. A newer request has told a position of its own.
      const std::lock_guard<std::mutex> lock(requestMutex_);
      if (requests_.number == 0) request_ = announcePosition(ms);
    }
    Opening opening{current_->source, std::move(current_->remote), current_->isAnnounced};
    opening.decoder->seek(ms);
    silence();
    opening_ = std::move(opening);
    return;
  }
  Voice* voice = makeVoice(current_->source, std::move(current_->decoder));
  voice->isAnnounced = current_->isAnnounced;
  moveVoice(*voice, ms);
  startVoice(voice);
}

Voice* Engine::makeVoice(const Source& source, std::unique_ptr<Decoder> decoder, std::unique_ptr<RemoteDecoder> remote) {
  voices_.push_back(std::make_unique<Voice>(static_cast<size_t>(rate_) * kRingSeconds));
  Voice& voice = *voices_.back();
  voice.source = source;
  voice.decoder = std::move(decoder);
  voice.remote = std::move(remote);
  const SampleSource& samples = voice.samples();
  voice.durationMs = samples.durationMs();
  voice.durationFrames = av_rescale(samples.totalFrames(), rate_, samples.rate());
  voice.gain = linearGain(source.gainDb);
  voice.epoch = epoch_;
  if (samples.rate() != rate_) voice.resampler = std::make_unique<Resampler>(samples.rate(), rate_);
  if (voice.remote) {
    voice.startFrame = voice.remote->startMs() * rate_ / 1000;
    voice.recoverySeconds = kRemoteRecoverySeconds;
  }
  return &voice;
}

/** Before anything is decoded into it. */
void Engine::moveVoice(Voice& voice, int64_t ms) {
  if (voice.durationMs > 0) ms = std::min(ms, voice.durationMs);
  voice.startFrame = ms * rate_ / 1000;
  voice.decoder->seek(ms * voice.decoder->rate() / 1000);
}

// Decoding.

/** Decodes the next stretch into the ring. False when that is full, the song over or the server too slow. */
bool Engine::feed(Voice& voice) {
  voice.isPending = false;
  if (voice.resampled.frames == 0) {
    if (voice.decoded.frames == 0) {
      if (voice.isDecoded) return false;
      const ReadResult result = voice.samples().read(voice.decoded);
      if (result != ReadResult::kSamples) {
        voice.isPending = result == ReadResult::kPending;
        if (result == ReadResult::kFailed) voice.error = voice.remote->error();
        voice.isDecoded = result == ReadResult::kEnd;
        return false;
      }
    }
    const Span slice = {voice.decoded.samples, std::min(voice.decoded.frames, kSliceFrames)};
    voice.decoded = {slice.samples + slice.frames * 2, voice.decoded.frames - slice.frames};
    if (!voice.resampler) {
      voice.resampled = slice;
    } else if (!voice.resampler->convert(slice, voice.resampled)) {
      voice.error = "The sample rate can not be changed";
      return false;
    }
  }
  const auto written = static_cast<int>(voice.ring.write(voice.resampled.samples, static_cast<size_t>(voice.resampled.frames)));
  voice.resampled = {voice.resampled.samples + written * 2, voice.resampled.frames - written};
  return voice.resampled.frames == 0;
}

/**
 * Ends a song that is fully decoded. A resampler still holds its last frames then, and what they
 * sound like depends on what follows: a song that joins at the same rate takes the resampler over.
 */
void Engine::finish(Voice& voice) {
  if (voice.resampler) {
    const bool isJoining = settings_.crossfadeMs == 0 && &voice != outgoing_;
    const auto left = static_cast<int64_t>(voice.ring.readable());
    if (isJoining && &voice != current_ && voice.ring.written() > rate_ * kJoinSeconds) return;
    if (isJoining && &voice == current_) {
      prepareNext();
      if (next_ && next_->resampler && next_->resampler->inputRate() == voice.resampler->inputRate() && next_->ring.written() == 0) {
        next_->resampler = std::move(voice.resampler);
      } else if (!next_ && left > rate_ * kJoinSeconds) {
        voice.wakeLevel.store(rate_ * kJoinSeconds, std::memory_order_release);
        return;
      }
    }
    if (voice.resampler) {
      if (voice.ring.capacity() - static_cast<size_t>(left) < kSliceFrames) {
        voice.wakeLevel.store(static_cast<int64_t>(voice.ring.capacity()) - kSliceFrames, std::memory_order_release);
        return;
      }
      const Span tail = voice.resampler->finish();
      voice.ring.write(tail.samples, static_cast<size_t>(tail.frames));
      voice.resampler.reset();
    }
  }
  voice.endFrame.store(voice.ring.written(), std::memory_order_release);
}

/** False when it stopped because something else was asked for. */
bool Engine::fill(Voice& voice) {
  if (voice.endFrame.load(std::memory_order_relaxed) >= 0) return true;
  while (feed(voice)) {
    if (hasRequests_.load(std::memory_order_acquire)) return false;
  }
  if (!voice.error.empty()) {
    giveUp(voice);
    return false;
  }
  if (voice.isDecoded) {
    finish(voice);
  } else if (voice.isPending) {
    // The server wakes the worker. The mixer only tells when the music stops.
    voice.wakeLevel.store(voice.ring.readable() > 0 ? 1 : 0, std::memory_order_release);
  } else {
    voice.wakeLevel.store(static_cast<int64_t>(voice.ring.capacity() / 2), std::memory_order_release);
  }
  return true;
}

/** The rest of the song can not be played. */
void Engine::giveUp(Voice& voice) {
  const Source source = voice.source;
  const std::string error = voice.error;
  if (&voice == outgoing_) {
    // The song after it plays already.
    voice.endFrame.store(voice.ring.written(), std::memory_order_release);
  } else if (&voice == next_) {
    dropNext();
    nextSource_.reset();
    fail(source, error);
  } else {
    startVoice(nullptr);
    fail(source, error);
    setWantsPlaying(false);
  }
}

void Engine::fill() {
  if ((current_ && !fill(*current_)) || (outgoing_ && !fill(*outgoing_))) {
    wake_.signal();
    return;
  }
  prepareNext();
  if (!next_) return;
  const bool isTurn = settings_.crossfadeMs > 0 || !current_ || current_->endFrame.load(std::memory_order_relaxed) >= 0;
  if (isTurn && !fill(*next_)) {
    wake_.signal();
    return;
  }
  if (isTurn && !next_->isSent && (next_->isDecoded || next_->ring.written() > rate_ * kPrimeSeconds)) {
    next_->isSent = true;
    send({MixerCommand::kSetNext, next_, 0});
    handleMixerEvents();
  }
}

/** Opens the next song once the current one comes close to its end. */
void Engine::prepareNext() {
  if (!nextSource_ || next_ || !(current_ || endedAtNs_)) return;
  const int preloadSeconds = nextSource_->remote ? kRemotePreloadSeconds : kPreloadSeconds;
  if (current_ && !current_->isDecoded) {
    const int64_t left = current_->durationFrames - current_->startFrame - current_->ring.consumed();
    if (left > rate_ * (static_cast<int64_t>(preloadSeconds) + settings_.crossfadeMs / 1000)) return;
  }
  if (nextSource_->remote) {
    if (!nextOpening_) nextOpening_ = Opening{*nextSource_, std::make_unique<RemoteDecoder>(nextSource_->remote, 0, wake_)};
    const RemoteDecoder::State state = nextOpening_->decoder->state();
    if (state == RemoteDecoder::State::kPending) return;
    Opening opening = std::move(*nextOpening_);
    nextOpening_.reset();
    if (state == RemoteDecoder::State::kFailed) {
      fail(*nextSource_, opening.decoder->error());
      nextSource_.reset();
    } else {
      next_ = makeVoice(*nextSource_, nullptr, std::move(opening.decoder));
    }
    return;
  }
  auto decoder = std::make_unique<Decoder>();
  const std::string error = decoder->open(nextSource_->path.c_str(), nextSource_->durationMs);
  if (!error.empty()) {
    fail(*nextSource_, error);
    nextSource_.reset();
    return;
  }
  next_ = makeVoice(*nextSource_, std::move(decoder));
}

/** Forgets the prepared song, but not that it is next. */
void Engine::dropNext() {
  nextOpening_.reset();
  if (!next_) return;
  Voice* voice = std::exchange(next_, nullptr);
  if (voice->isSent) {
    send({MixerCommand::kSetNext, nullptr, 0});
  } else {
    freeVoice(voice);
  }
}

// Settings and the device.

void Engine::sendSettings() {
  MixerSettings settings;
  settings.equalizer = EqualizerTargets::of(settings_.equalizer, rate_);
  // Cubic, like most mixers: half way sounds about half as loud.
  const double volume = std::clamp(settings_.volume, 0.0, 1.0);
  settings.gain = volume * volume * volume;
  settings.crossfadeFrames = static_cast<int64_t>(settings_.crossfadeMs) * rate_ / 1000;
  mixer_.update(settings);
  if (!isRunning_) mixer_.applyCommands();
}

void Engine::setWantsPlaying(bool isPlaying, int64_t dueNs) {
  if (wantsPlaying_ == isPlaying) return;
  wantsPlaying_ = isPlaying;
  send({isPlaying ? MixerCommand::kPlay : MixerCommand::kPause});
  Event event{Event::kPlayingChanged};
  event.isPlaying = isPlaying;
  post(std::move(event), dueNs);
}

/** Only while the device is stopped. */
void Engine::changeRate(int sampleRate) {
  const int64_t position = positionMs();
  rate_ = sampleRate;
  mixer_.configure(rate_);
  if (current_) jump(position);
  sendSettings();
}

Output::Device Engine::targetDevice() {
  Output::Device target;
  for (Output::Device& device : output_->devices()) {
    if (device.id == selectedDevice_) return device;
    if (device.isDefault || target.id.empty()) target = std::move(device);
  }
  return target;
}

void Engine::updateOutput() {
  const bool isNeeded = wantsPlaying_ && (current_ || endedAtNs_ || opening_);
  if (isNeeded && !isRunning_) {
    if (!startOutput()) setWantsPlaying(false);
  } else if (!isNeeded && isRunning_ && mixer_.hasTakenCommands() && mixer_.isQuiet()) {
    stopOutput();
  }
}

bool Engine::startOutput() {
  if (!openDevice_) {
    const Output::Device target = targetDevice();
    if (target.id.empty() || !output_->open(target, renderMixer, &mixer_)) return false;
    openDevice_ = target;
    if (output_->sampleRate() != rate_) changeRate(output_->sampleRate());
  }
  isRunning_ = true;
  mixer_.setRunning(true, output_->latencyFrames());
  if (output_->start()) return true;
  stopOutput();
  output_->close();
  openDevice_.reset();
  return false;
}

void Engine::stopOutput() {
  output_->stop();
  isRunning_ = false;
  mixer_.setRunning(false, 0);
  mixer_.applyCommands();
  handleMixerEvents();
}

/** Moves to the device that should play now, if that is another one than before or works differently. */
void Engine::refreshOutput() {
  std::vector<Output::Device> devices = output_->devices();
  const Output::Device target = targetDevice();
  const bool isMoving = openDevice_ && (openDevice_->id != target.id || openDevice_->sampleRate != target.sampleRate);
  if (isMoving) {
    // What was on its way to the old device was not heard.
    const int64_t position = positionMs();
    if (isRunning_) stopOutput();
    output_->close();
    openDevice_.reset();
    if (current_) jump(position);
    updateOutput();
  }
  if (isMoving || devices != knownDevices_) {
    knownDevices_ = std::move(devices);
    Event event{Event::kDeviceChanged};
    if (!target.id.empty()) event.device = target;
    post(std::move(event));
  }
}

// Events.

/** Nothing is heard because a server has not sent it yet. */
bool Engine::isHeldUp() const {
  return opening_ || (current_ ? current_->isPending && current_->ring.readable() == 0 : nextOpening_.has_value());
}

void Engine::reportLoading() {
  const bool isLoading = wantsPlaying_ && isHeldUp();
  if (isLoading == isLoading_) return;
  isLoading_ = isLoading;
  Event event{Event::kLoadingChanged};
  event.isPlaying = isLoading;
  post(std::move(event));
}

/** Delivers [event] at [dueNs], and never before one that was posted earlier. */
void Engine::post(Event event, int64_t dueNs) {
  if (!scheduled_.empty()) dueNs = std::max(dueNs, scheduled_.back().dueNs);
  scheduled_.push_back({dueNs, std::move(event)});
}

void Engine::deliverEvents() {
  const int64_t now = nowNs();
  while (!scheduled_.empty() && (!isRunning_ || isOffline_ || scheduled_.front().dueNs <= now)) {
    const std::lock_guard<std::mutex> lock(eventMutex_);
    events_.push_back(std::move(scheduled_.front().event));
    scheduled_.pop_front();
    eventAdded_.notify_all();
  }
}

}  // namespace pixelplayer
