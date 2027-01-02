#pragma once

#include <array>
#include <cstdint>

namespace pixelplayer {

constexpr int kBandCount = 10;

struct EqualizerSettings {
  bool isEnabled = false;
  double preampDb = 0;
  std::array<double, kBandCount> bandsDb = {};
};

/** What the filters move towards at one sample rate. Made outside the audio callback, as it takes longer. */
struct EqualizerTargets {
  std::array<double, kBandCount> bandsDb = {};
  /** Preamp less the headroom for the highest boost of the curve. */
  double gainDb = 0;

  static EqualizerTargets of(const EqualizerSettings& settings, int sampleRate);
};

/**
 * The ten graphic bands, preamp and peak limiter of EqualizerDsp.kt in the Android app, with the
 * same maths: settings glide, boosts are paid for with headroom, and the limiter catches the rest.
 */
class Equalizer {
 public:
  /** Forgets everything that was heard. */
  void configure(int sampleRate);
  void setTargets(const EqualizerTargets& targets);
  /** Goes to the targets at once. Only while nothing is heard. */
  void jumpToTargets();

  /** Interleaved stereo in place. Bit-transparent at neutral settings, but for peaks if [isLimiting]. */
  void process(double* samples, int frames, bool isLimiting);

 private:
  void glide();
  void design(int band);
  void runFilters(double* samples, int frames);
  void runOutput(double* samples, int frames);

  int sampleRate_ = 48'000;
  EqualizerTargets target_;
  EqualizerTargets current_;
  double coefficients_[kBandCount][5] = {};
  double state_[kBandCount][4] = {};
  double glideAlpha_ = 0;
  double releaseAlpha_ = 0;
  double linearGain_ = 1;
  double limiterGain_ = 1;
  bool isGliding_ = false;
};

}  // namespace pixelplayer
