#pragma once

#include <condition_variable>
#include <memory>
#include <mutex>
#include <string>
#include <thread>

#include "decoder.h"
#include "remote_file.h"
#include "sync.h"

namespace pixelplayer {

/**
 * Decodes a song while it loads, on a thread of its own, which alone waits for the network. The
 * engine's worker uses this one and is woken when there is something new for it.
 */
class RemoteDecoder final : public SampleSource {
 public:
  RemoteDecoder(std::shared_ptr<RemoteFile> file, int64_t startMs, Semaphore& wake);
  ~RemoteDecoder() override;
  RemoteDecoder(const RemoteDecoder&) = delete;
  RemoteDecoder& operator=(const RemoteDecoder&) = delete;

  enum class State { kPending, kReady, kFailed };
  /** Pending after the start and after a seek, until enough is decoded to play from there. */
  State state();
  const std::string& error() const { return error_; }
  /** Where the samples begin, which is not behind the end of the song. Once it is ready. */
  int64_t startMs() const { return startMs_; }

  /** Nothing may be read until it is ready again. */
  void seek(int64_t ms);

  int rate() const override { return decoder_->rate(); }
  int64_t totalFrames() const override { return decoder_->totalFrames(); }
  int64_t durationMs() const override { return decoder_->durationMs(); }
  ReadResult read(Span& span) override;

 private:
  void run();
  bool open();
  bool store(Span span);

  const std::shared_ptr<RemoteFile> file_;
  Semaphore& wake_;
  RemoteReader reader_;

  // Made by the thread, and left alone by it while the state is ready.
  std::unique_ptr<Decoder> decoder_;
  std::string error_;
  int64_t startMs_ = 0;

  std::mutex mutex_;
  std::condition_variable changed_;
  std::unique_ptr<FrameRing> ring_;
  State state_ = State::kPending;
  int64_t seekMs_ = -1;
  bool isEnded_ = false;
  bool isBroken_ = false;
  bool isClosing_ = false;
  /** The worker found nothing to read, or waits for the state. */
  bool isAwaited_ = true;
  /** What the last read() gave out. */
  size_t borrowed_ = 0;

  std::thread thread_;
};

}  // namespace pixelplayer
