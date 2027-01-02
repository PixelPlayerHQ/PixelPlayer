#pragma once

#include <condition_variable>
#include <deque>
#include <mutex>
#include <optional>
#include <string>
#include <thread>
#include <vector>

#include "mixer.h"
#include "output.h"

namespace pixelplayer {

struct Settings {
  double volume = 1;
  int crossfadeMs = 0;
  EqualizerSettings equalizer;
};

struct Event {
  enum Kind { kStarted, kPlayingChanged, kEnded, kFailed, kDeviceChanged, kLoadingChanged } kind;
  int64_t token = 0;
  int64_t durationMs = 0;
  /** Or whether it is loading. */
  bool isPlaying = false;
  std::string message;
  std::optional<Output::Device> device;
};

/**
 * Decodes on one worker thread and plays through [Output]. Calls come from any thread and only
 * leave a note for the worker, which alone touches files, decoders and the device. Songs on a
 * server have a thread of their own ([RemoteDecoder]), so that the worker never waits for them.
 *
 * The worker sleeps while nothing plays, and about 2.5 s at a time while a song does.
 */
class Engine {
 public:
  /** Plays on a device, on its own threads. */
  explicit Engine(std::unique_ptr<Output> output);
  /** Plays into render() instead, which then does all the work. */
  explicit Engine(int sampleRate);
  ~Engine() { close(); }

  void play(Source source, int64_t startMs, bool isPaused);
  void setNext(std::optional<Source> source);
  void setPlaying(bool isPlaying);
  void stop();
  void seek(int64_t ms);
  void update(const Settings& settings);
  void selectOutput(std::string deviceId);

  int64_t positionMs() const;
  std::vector<Output::Device> devices() { return output_->devices(); }
  /** Waits for an event if [isWaiting]. Empty when there is none, or once the engine is closed. */
  std::optional<Event> nextEvent(bool isWaiting);
  void close();

  void render(float* output, int frames);

 private:
  /** What was asked for since the worker last looked. Later calls replace what they make pointless. */
  struct Requests {
    std::optional<Source> play;
    int64_t startMs = 0;
    bool isStop = false;
    std::optional<int64_t> seekMs;
    bool hasNext = false;
    std::optional<Source> next;
    std::optional<bool> isPlaying;
    std::optional<Settings> settings;
    std::optional<std::string> deviceId;
    uint32_t number = 0;
  };
  /** A song on a server that is not ready to play, at its start or after a jump. */
  struct Opening {
    Source source;
    std::unique_ptr<RemoteDecoder> decoder;
    bool isAnnounced = false;
  };
  struct ScheduledEvent {
    int64_t dueNs;
    Event event;
  };

  void run();
  void step();
  template <typename Change>
  void request(Change change);
  uint32_t announcePosition(int64_t ms);
  bool canSend() const { return !isRunning_ || mixer_.hasTakenCommands(); }
  void send(MixerCommand command);

  void handleMixerEvents();
  void applyRequests();
  void applyPlay(const Source& source, int64_t startMs);
  void finishOpening();
  void fill();
  bool fill(Voice& voice);
  bool feed(Voice& voice);
  void finish(Voice& voice);
  void giveUp(Voice& voice);
  void prepareNext();
  void dropNext();
  Voice* makeVoice(const Source& source, std::unique_ptr<Decoder> decoder, std::unique_ptr<RemoteDecoder> remote = nullptr);
  void moveVoice(Voice& voice, int64_t ms);
  void startVoice(Voice* voice);
  void silence();
  void jump(int64_t ms);
  void fail(const Source& source, std::string message);
  void freeVoice(Voice* voice);

  void sendSettings();
  void setWantsPlaying(bool isPlaying, int64_t dueNs = 0);
  void changeRate(int sampleRate);
  void updateOutput();
  bool startOutput();
  void stopOutput();
  void refreshOutput();
  Output::Device targetDevice();

  bool isHeldUp() const;
  void reportLoading();

  void post(Event event, int64_t dueNs = 0);
  void deliverEvents();
  int64_t timeoutMs() const;

  const std::unique_ptr<Output> output_;
  const bool isOffline_;
  Semaphore wake_;
  Mixer mixer_{wake_};

  std::mutex requestMutex_;
  Requests requests_;
  uint32_t lastRequest_ = 0;
  std::atomic<bool> hasRequests_{false};
  std::atomic<uint64_t> requestedPosition_{0};
  std::atomic<bool> isOutputChanged_{false};
  std::atomic<bool> isClosing_{false};

  std::mutex eventMutex_;
  std::condition_variable eventAdded_;
  std::deque<Event> events_;
  bool isClosed_ = false;

  // Only for the worker.
  std::vector<std::unique_ptr<Voice>> voices_;
  Voice* current_ = nullptr;
  Voice* next_ = nullptr;
  /** The song before, which the mixer still fades out. It may need more than what was decoded ahead. */
  Voice* outgoing_ = nullptr;
  std::optional<Source> nextSource_;
  std::optional<Opening> opening_;      // becomes current_
  std::optional<Opening> nextOpening_;  // becomes next_
  bool isLoading_ = false;
  uint32_t epoch_ = 0;
  uint32_t request_ = 0;
  /** The mixer is through with the last song and waits for the next one, since then. */
  std::optional<int64_t> endedAtNs_;
  bool wantsPlaying_ = false;
  Settings settings_;
  int rate_ = 48'000;
  std::string selectedDevice_;
  std::optional<Output::Device> openDevice_;
  std::vector<Output::Device> knownDevices_;
  bool isRunning_ = false;
  int64_t sentAtNs_ = 0;
  std::deque<ScheduledEvent> scheduled_;

  std::thread worker_;
};

}  // namespace pixelplayer
