#pragma once

#include <cstdint>
#include <string>
#include <vector>

#include "media_file.h"

extern "C" {
#include <libswresample/swresample.h>
}

namespace pixelplayer {

/** Interleaved stereo samples. They belong to whoever returned them and last until its next call. */
struct Span {
  const float* samples = nullptr;
  int frames = 0;
};

/**
 * A file as stereo float samples at its own rate, without the padding that its encoder added.
 * Positions are sample-exact in every format.
 */
class Decoder {
 public:
  Decoder() = default;
  ~Decoder();
  Decoder(const Decoder&) = delete;
  Decoder& operator=(const Decoder&) = delete;

  /** Returns an empty string, or why the file cannot be played. */
  std::string open(const char* path);

  int rate() const { return rate_; }
  /** See MediaFile::duration(). */
  int64_t totalFrames() const { return totalFrames_; }
  int64_t durationMs() const { return file_.duration({1, 1000}); }

  /** What read() returns next starts at [frame]. A frame after the end leads to the end. */
  void seek(int64_t frame);

  /** Empty at the end. Damaged parts are left out. */
  Span read();

 private:
  bool decodeFrame();
  bool seekWithMargin(int64_t frame, int64_t margin);
  Span convert();
  void configureConverter();

  MediaFile file_;
  AVCodecContext* codec_ = nullptr;
  AVPacket* packet_ = nullptr;
  AVFrame* frame_ = nullptr;
  SwrContext* converter_ = nullptr;
  AVChannelLayout layout_ = {};
  int format_ = AV_SAMPLE_FMT_NONE;
  int inputRate_ = 0;
  int rate_ = 0;
  int64_t totalFrames_ = 0;
  int64_t firstPts_ = AV_NOPTS_VALUE;
  int64_t framePosition_ = 0;  // of frame_, in frames at rate_
  bool isPositionKnown_ = true;
  bool isOgg_ = false;
  Span pending_;
  std::vector<float> samples_;
};

/** Changes the rate of a stereo stream. Songs that follow each other at one rate can share one. */
class Resampler {
 public:
  Resampler(int from, int to);
  ~Resampler() { swr_free(&context_); }
  Resampler(const Resampler&) = delete;
  Resampler& operator=(const Resampler&) = delete;

  int inputRate() const { return inputRate_; }
  Span convert(Span input);
  /** The last frames that waited for more input. Nothing may be converted afterwards. */
  Span finish() { return run(nullptr, 0); }

 private:
  Span run(const float* input, int frames);

  SwrContext* context_ = nullptr;
  int inputRate_;
  std::vector<float> samples_;
};

}  // namespace pixelplayer
