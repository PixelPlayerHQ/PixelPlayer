#pragma once

#include <cstdint>
#include <string>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
}

namespace pixelplayer {

/** An opened file and the audio stream to play in it. Everything else in it is skipped on reading. */
class MediaFile {
 public:
  MediaFile() = default;
  ~MediaFile() { avformat_close_input(&format_); }
  MediaFile(const MediaFile&) = delete;
  MediaFile& operator=(const MediaFile&) = delete;

  /** Returns an empty string, or why the file cannot be played. */
  std::string open(const char* path);

  AVFormatContext* format() const { return format_; }
  AVStream* stream() const { return stream_; }
  const AVCodec* codec() const { return codec_; }

  /** Length of what is heard at [timeBase], 0 if unknown. Off by some ms in MP4 files, exact elsewhere. */
  int64_t duration(AVRational timeBase) const;
  /** Encoded audio bytes after the header. */
  int64_t audioBytes() const { return audioBytes_; }

 private:
  void measureDuration();

  AVFormatContext* format_ = nullptr;
  AVStream* stream_ = nullptr;
  const AVCodec* codec_ = nullptr;
  int64_t audioBytes_ = 0;
  int64_t measuredDuration_ = 0;
};

std::string errorText(int error);

}  // namespace pixelplayer
