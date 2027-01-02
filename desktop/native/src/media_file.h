#pragma once

#include <cstdint>
#include <memory>
#include <string>

extern "C" {
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
}

namespace pixelplayer {

class RemoteReader;

/** An opened file and the audio stream to play in it. Everything else in it is skipped on reading. */
class MediaFile {
 public:
  MediaFile() = default;
  ~MediaFile();
  MediaFile(const MediaFile&) = delete;
  MediaFile& operator=(const MediaFile&) = delete;

  /**
   * Returns an empty string, or why the file cannot be played. [knownDurationMs] is for a file that
   * does not tell its length, 0 if nobody knows it.
   */
  std::string open(const char* path, int64_t knownDurationMs = 0);
  /** The same for a song that is still being loaded. [reader] has to outlast this. */
  std::string open(RemoteReader& reader);
  /** After a read of the reader was interrupted, before the next seek. */
  void forgetInterruption();

  AVFormatContext* format() const { return format_; }
  AVStream* stream() const { return stream_; }
  const AVCodec* codec() const { return codec_; }

  /** Length of what is heard at [timeBase], 0 if unknown. Off by some ms in MP4 files, exact elsewhere. */
  int64_t duration(AVRational timeBase) const;
  /** Whether the file itself tells its length. Otherwise it is the known one, a measured one or a guess. */
  bool tellsDuration() const { return format_->duration_estimation_method != AVFMT_DURATION_FROM_BITRATE; }
  /**
   * Measures a length that the file does not tell. Reads all of it, which takes some ms for a song on
   * an SSD but long on a slow drive, and leaves it at its end.
   */
  void measureDuration();
  /** Encoded audio bytes after the header. */
  int64_t audioBytes() const { return audioBytes_; }

 private:
  std::string findAudio(int64_t knownDurationMs);

  AVFormatContext* format_ = nullptr;
  /** Null for a file that FFmpeg reads by itself. */
  AVIOContext* input_ = nullptr;
  /** What [input_] reads from, if nobody else has it. */
  std::shared_ptr<void> reader_;
  AVStream* stream_ = nullptr;
  const AVCodec* codec_ = nullptr;
  int64_t audioBytes_ = 0;
  /** Instead of what FFmpeg guesses, in the time base of the stream. */
  int64_t betterDuration_ = 0;
};

std::string errorText(int error);

}  // namespace pixelplayer
