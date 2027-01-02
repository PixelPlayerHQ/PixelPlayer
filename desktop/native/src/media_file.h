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

  /** In ms, 0 if unknown. An estimate for files that don't tell, such as an MP3 without a Xing header. */
  int64_t durationMs() const;
  /** Encoded audio bytes after the header. */
  int64_t audioBytes() const { return audioBytes_; }

 private:
  AVFormatContext* format_ = nullptr;
  AVStream* stream_ = nullptr;
  const AVCodec* codec_ = nullptr;
  int64_t audioBytes_ = 0;
};

std::string errorText(int error);

}  // namespace pixelplayer
