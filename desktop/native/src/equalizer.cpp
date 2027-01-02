#include "equalizer.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace pixelplayer {

namespace {

constexpr double kBandHz[kBandCount] = {31, 62, 125, 250, 500, 1'000, 2'000, 4'000, 8'000, 16'000};
constexpr double kMaxBandDb = 15;
constexpr double kBandQ = 1.41;  // one octave per band
constexpr double kNyquistLimit = 0.45;
constexpr double kReleaseSeconds = 0.08;
constexpr double kGlideSeconds = 0.025;
constexpr int kGlideFrames = 32;
constexpr int kResponsePoints = 160;
constexpr double kSnapDb = 1e-3;

/** Two doubles, one per channel. */
typedef double Stereo __attribute__((vector_size(16), aligned(8)));

double toLinear(double db) { return std::pow(10.0, db / 20); }

/** Peaking filter of the Audio EQ Cookbook as b0, b1, b2, a1, a2. */
void designPeaking(int sampleRate, double hz, double gainDb, double* out) {
  const double a = std::pow(10.0, gainDb / 40);
  const double w = 2 * M_PI * hz / sampleRate;
  const double alpha = std::sin(w) / (2 * kBandQ);
  const double a0 = 1 + alpha / a;
  out[0] = (1 + alpha * a) / a0;
  out[1] = -2 * std::cos(w) / a0;
  out[2] = (1 - alpha * a) / a0;
  out[3] = out[1];
  out[4] = (1 - alpha / a) / a0;
}

double powerGain(const double* c, double w) {
  const double cos1 = std::cos(w), sin1 = std::sin(w), cos2 = std::cos(2 * w), sin2 = std::sin(2 * w);
  const double numRe = c[0] + c[1] * cos1 + c[2] * cos2;
  const double numIm = c[1] * sin1 + c[2] * sin2;
  const double denRe = 1 + c[3] * cos1 + c[4] * cos2;
  const double denIm = c[3] * sin1 + c[4] * sin2;
  return (numRe * numRe + numIm * numIm) / (denRe * denRe + denIm * denIm);
}

/** Highest boost of the curve between 20 Hz and 20 kHz, at least 0. */
double peakResponseDb(const std::array<double, kBandCount>& bandsDb, int sampleRate) {
  if (std::none_of(bandsDb.begin(), bandsDb.end(), [](double db) { return db > 0; })) return 0;
  const double maxHz = std::min(20'000.0, sampleRate / 2.0);
  double coefficients[kBandCount][5];
  double hz[kResponsePoints + kBandCount];
  int points = 0;
  for (int i = 0; i < kResponsePoints; i++) hz[points++] = 20 * std::pow(maxHz / 20, i / (kResponsePoints - 1.0));
  for (int b = 0; b < kBandCount; b++) {
    if (bandsDb[b] == 0) continue;
    designPeaking(sampleRate, kBandHz[b], bandsDb[b], coefficients[b]);
    // A narrow boost can peak between two points of the grid.
    if (bandsDb[b] > 0 && kBandHz[b] <= maxHz) hz[points++] = kBandHz[b];
  }
  double peakDb = 0;
  for (int i = 0; i < points; i++) {
    double power = 1;
    for (int b = 0; b < kBandCount; b++) {
      if (bandsDb[b] != 0) power *= powerGain(coefficients[b], 2 * M_PI * hz[i] / sampleRate);
    }
    peakDb = std::max(peakDb, 10 * std::log10(power));
  }
  return peakDb;
}

}  // namespace

EqualizerTargets EqualizerTargets::of(const EqualizerSettings& settings, int sampleRate) {
  EqualizerTargets targets;
  if (!settings.isEnabled) return targets;
  for (int b = 0; b < kBandCount; b++) {
    // A filter near half the sample rate would be unstable.
    if (kBandHz[b] < kNyquistLimit * sampleRate) {
      targets.bandsDb[b] = std::clamp(settings.bandsDb[b], -kMaxBandDb, kMaxBandDb);
    }
  }
  targets.gainDb = settings.preampDb - std::max(0.0, peakResponseDb(targets.bandsDb, sampleRate) + settings.preampDb);
  return targets;
}

void Equalizer::configure(int sampleRate) {
  sampleRate_ = sampleRate;
  glideAlpha_ = 1 - std::exp(-kGlideFrames / (kGlideSeconds * sampleRate));
  releaseAlpha_ = 1 - std::exp(-1 / (kReleaseSeconds * sampleRate));
  memset(state_, 0, sizeof state_);
  limiterGain_ = 1;
  // Until the targets for this rate arrive, a filter could be one that is unstable at it.
  target_ = {};
  jumpToTargets();
}

void Equalizer::setTargets(const EqualizerTargets& targets) {
  target_ = targets;
  isGliding_ = current_.bandsDb != target_.bandsDb || current_.gainDb != target_.gainDb;
}

void Equalizer::jumpToTargets() {
  current_ = target_;
  for (int b = 0; b < kBandCount; b++) design(b);
  linearGain_ = toLinear(current_.gainDb);
  isGliding_ = false;
}

/** A band at 0 dB is skipped, and starts from silence when it comes back. */
void Equalizer::design(int band) {
  if (current_.bandsDb[band] == 0) {
    memset(state_[band], 0, sizeof state_[band]);
  } else {
    designPeaking(sampleRate_, kBandHz[band], current_.bandsDb[band], coefficients_[band]);
  }
}

void Equalizer::glide() {
  const auto approach = [this](double& value, double target) {
    value = std::abs(target - value) < kSnapDb ? target : value + (target - value) * glideAlpha_;
  };
  for (int b = 0; b < kBandCount; b++) {
    if (current_.bandsDb[b] == target_.bandsDb[b]) continue;
    approach(current_.bandsDb[b], target_.bandsDb[b]);
    design(b);
  }
  if (current_.gainDb != target_.gainDb) {
    approach(current_.gainDb, target_.gainDb);
    linearGain_ = toLinear(current_.gainDb);
  }
  isGliding_ = current_.bandsDb != target_.bandsDb || current_.gainDb != target_.gainDb;
}

void Equalizer::process(double* samples, int frames, bool isLimiting) {
  while (isGliding_ && frames > 0) {
    const int block = std::min(frames, kGlideFrames);
    glide();
    runFilters(samples, block);
    runOutput(samples, block);
    samples += block * 2;
    frames -= block;
  }
  if (frames <= 0) return;
  runFilters(samples, frames);
  if (isLimiting || linearGain_ != 1 || limiterGain_ != 1 || current_.bandsDb != EqualizerTargets{}.bandsDb) {
    runOutput(samples, frames);
  }
}

void Equalizer::runFilters(double* samples, int frames) {
  auto* data = reinterpret_cast<Stereo*>(samples);
  for (int b = 0; b < kBandCount; b++) {
    if (current_.bandsDb[b] == 0) continue;
    const double* c = coefficients_[b];
    auto* state = reinterpret_cast<Stereo*>(state_[b]);
    Stereo s1 = state[0], s2 = state[1];
    // Transposed direct form II.
    for (int i = 0; i < frames; i++) {
      const Stereo x = data[i];
      const Stereo y = c[0] * x + s1;
      s1 = c[1] * x - c[3] * y + s2;
      s2 = c[2] * x - c[4] * y;
      data[i] = y;
    }
    state[0] = s1;
    state[1] = s2;
  }
}

void Equalizer::runOutput(double* samples, int frames) {
  const double gain = linearGain_;
  double limiter = limiterGain_;
  for (int i = 0; i < frames * 2; i += 2) {
    double left = samples[i] * gain;
    double right = samples[i + 1] * gain;
    const double peak = std::max(std::abs(left), std::abs(right));
    if (peak > 1 || limiter != 1) {
      const double required = peak > 1 ? 1 / peak : 1;
      if (required < limiter) {
        limiter = required;
      } else {
        limiter += (required - limiter) * releaseAlpha_;
        if (limiter > 0.9999) limiter = 1;
      }
      left *= limiter;
      right *= limiter;
    }
    samples[i] = left;
    samples[i + 1] = right;
  }
  limiterGain_ = limiter;
}

}  // namespace pixelplayer
