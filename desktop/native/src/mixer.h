#pragma once

#include <array>
#include <atomic>
#include <cstdint>
#include <memory>
#include <string>

#include "decoder.h"
#include "equalizer.h"
#include "remote_decoder.h"
#include "sync.h"

namespace pixelplayer {

struct Source {
  int64_t token = 0;
  std::string path;
  double gainDb = 0;
  /** Instead of a path: a song on a server. */
  std::shared_ptr<RemoteFile> remote;
  /** What the library knows, for a file that does not tell its length. 0 if unknown. */
  int64_t durationMs = 0;
  bool operator==(const Source& other) const {
    return token == other.token && path == other.path && gainDb == other.gainDb && remote == other.remote &&
           durationMs == other.durationMs;
  }
};

/**
 * One decoded stretch of a song: from a start position to its end, or until a seek replaces it.
 * The worker makes it, fills it and frees it; the mixer plays it and hands it back.
 */
struct Voice {
  explicit Voice(size_t ringFrames) : ring(ringFrames) {}

  // Fixed before the mixer gets it.
  Source source;
  int64_t durationMs = 0;
  int64_t startFrame = 0;     // position of the first frame in the song, at the device's rate
  int64_t durationFrames = 0; // of the whole song, at the device's rate; may be an estimate
  double gain = 1;
  /** Starts in the middle of a sound, which would click. */
  bool needsFadeIn = false;
  /** What has to be ready again before it goes on after it ran dry. */
  double recoverySeconds = 0.1;
  /** Counts the jumps: what the mixer reports about a voice from before the last one is out of date. */
  uint32_t epoch = 0;

  FrameRing ring;
  /** Frames in the ring over its whole life, known once everything is decoded. */
  std::atomic<int64_t> endFrame{-1};
  /** The mixer wakes the worker once when fewer frames than this are left. */
  std::atomic<int64_t> wakeLevel{0};

  // Only for the worker.
  std::unique_ptr<Decoder> decoder;
  std::unique_ptr<RemoteDecoder> remote;  // instead of a decoder
  SampleSource& samples() const { return remote ? static_cast<SampleSource&>(*remote) : *decoder; }
  std::unique_ptr<Resampler> resampler;
  Span decoded;
  Span resampled;
  bool isDecoded = false;
  /** The next samples have not come from the server yet. */
  bool isPending = false;
  /** Why it does not go on, if something is wrong. */
  std::string error;
  bool isSent = false;
  /** Whether the app knows that this song plays; a seek makes a new voice of the same song. */
  bool isAnnounced = false;
};

struct MixerCommand {
  enum Kind { kSwitch, kSetNext, kPlay, kPause, kStop, kAcknowledge } kind;
  Voice* voice = nullptr;
  /** See Mixer::position(). */
  uint32_t request = 0;
};

struct MixerEvent {
  enum Kind { kStarted, kEnded, kRetired } kind;
  Voice* voice;
  /** When it reaches the ears. */
  int64_t audibleAtNs;
};

struct MixerSettings {
  EqualizerTargets equalizer;
  double gain = 1;
  int64_t crossfadeFrames = 0;
};

/**
 * Everything between the decoded songs and the sound device. render() runs in the audio callback:
 * it never locks, allocates or waits. While no device runs, the worker calls applyCommands() instead.
 */
class Mixer {
 public:
  explicit Mixer(Semaphore& wake) : wake_(wake) {}

  // For the worker.
  bool send(const MixerCommand& command) { return commands_.push(command); }
  bool hasTakenCommands() const { return commands_.isEmpty(); }
  void update(const MixerSettings& settings) { settings_.put(settings); }
  std::optional<MixerEvent> nextEvent() { return events_.pop(); }
  /** Nothing is heard any more, not even what the device still had in its buffers. */
  bool isQuiet() const { return isQuiet_.load(std::memory_order_acquire); }

  // For the worker while the device is stopped.
  void configure(int sampleRate);
  void applyCommands() { applyCommands(true); }
  void setRunning(bool isRunning, int latencyFrames);

  // For the device.
  void render(float* output, int frames, int64_t nowNs);

  // For any thread.
  struct Position {
    int64_t ms;
    /** The newest request (a jump or a stop) that this position takes into account. */
    uint32_t request;
  };
  Position position(int64_t nowNs) const;

 private:
  static constexpr int kBlock = 512;
  static constexpr int kMaxFading = 4;

  /** From 0 to 1 or back in a fixed time, without corners at the ends. */
  struct Fade {
    double level = 1;
    double step = 0;
    bool isMoving() const { return step != 0; }
    void go(bool isIn, double stepSize) { step = (isIn ? level < 1 : level > 0) ? (isIn ? stepSize : -stepSize) : 0; }
    double next();
  };

  struct Playing {
    Voice* voice = nullptr;
    Fade fade;
    double gain = 1;
    double gainStep = 0;
    bool isStarved = false;
  };

  /** What position() needs, readable while the next state is written. */
  struct Timeline {
    std::atomic<uint32_t> version{0};
    std::atomic<int64_t> blockStartNs{0}, blockEnd{0}, blockFrames{0};
    std::atomic<int64_t> heardUntil{0}, positionThen{0};       // of the current voice
    std::atomic<int64_t> segmentStart{0}, segmentPosition{0};  // where it began, or went on after a pause
    std::atomic<int64_t> lastPosition{-1};                     // of the song before, when that one ended by itself
    std::atomic<int64_t> rate{48'000};
    std::atomic<uint32_t> request{0};
  };

  void applyCommands(bool isIdle);
  void mix(int frames);
  int play(Playing& playing, double* output, int frames, const double* levels);
  void startCrossfade();
  void advance(int offset);
  void setCurrent(Voice* voice, bool isFadingIn);
  void fadeOut(Playing& playing, bool isIdle);
  void retire(Playing& playing);
  void retire(Voice* voice);
  void report(MixerEvent::Kind kind, Voice* voice, int offset);
  int64_t remaining(const Playing& playing) const;
  void startSegment(int offset, bool followsLast);
  void publish(int frames);

  Semaphore& wake_;
  SpscQueue<MixerCommand, 16> commands_;
  SpscQueue<MixerEvent, 64> events_;
  Mailbox<MixerSettings> settings_;

  int sampleRate_ = 48'000;
  double fadeStep_ = 0;
  Equalizer equalizer_;
  double outputGain_ = 1;
  double outputGainTarget_ = 1;
  int64_t crossfadeFrames_ = 0;

  Playing current_;
  Playing outgoing_;  // the song before, while it is crossfaded
  double crossfade_ = 0;
  std::array<Playing, kMaxFading> fading_ = {};
  Voice* next_ = nullptr;
  bool isPlaying_ = false;
  Fade master_{0, 0};

  int64_t clock_ = 0;  // frames rendered in all
  int64_t nowNs_ = 0;
  int64_t quietFrames_ = 0;
  int64_t segmentStart_ = 0;
  int64_t segmentPosition_ = 0;
  int64_t heardUntil_ = 0;
  int64_t positionThen_ = 0;
  int64_t lastPosition_ = -1;
  uint32_t request_ = 0;
  bool hasTakenCommand_ = false;

  double mixed_[kBlock * 2] = {};
  double levels_[2][kBlock] = {};

  std::atomic<bool> isQuiet_{true};
  std::atomic<bool> isRunning_{false};
  std::atomic<int64_t> latencyFrames_{0};
  Timeline timeline_;
};

}  // namespace pixelplayer
