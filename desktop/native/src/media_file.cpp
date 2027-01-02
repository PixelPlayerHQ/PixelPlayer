#include "media_file.h"

#include <algorithm>
#include <cstring>

#include "platform.h"
#include "remote_file.h"

namespace pixelplayer {

namespace {

[[maybe_unused]] const bool isLogSilenced = [] {
  av_log_set_callback([](void*, int, const char*, va_list) {});
  return true;
}();

/** FFmpeg keeps FLAC's stream info as it is and looks for the format in the first packets, which takes longer. */
void readFlacHeader(AVCodecParameters* audio) {
  if (audio->codec_id != AV_CODEC_ID_FLAC || audio->sample_rate > 0 || audio->extradata_size < 34) return;
  const uint8_t* info = audio->extradata + 10;
  audio->sample_rate = info[0] << 12 | info[1] << 4 | info[2] >> 4;
  av_channel_layout_default(&audio->ch_layout, (info[2] >> 1 & 7) + 1);
  audio->bits_per_raw_sample = ((info[2] & 1) << 4 | info[3] >> 4) + 1;
}

/** Whether only reading packets tells what the header does not. */
bool needsPackets(const AVStream* stream, const AVFormatContext* format) {
  const AVCodecParameters* audio = stream->codecpar;
  const bool hasDuration = stream->duration > 0 || format->duration > 0;
  // The header of an HE-AAC file holds half of the real sample rate.
  return audio->sample_rate <= 0 || audio->ch_layout.nb_channels <= 0 || audio->codec_id == AV_CODEC_ID_AAC || !hasDuration;
}

constexpr int kInputBuffer = 32 << 10;

#ifdef _WIN32
/** As long as FFmpeg itself has a file open, nobody can rename or delete it. */
class FileReader {
 public:
  int open(const char* path) { return file_.open(path); }
  int read(uint8_t* buffer, int size) {
    const auto count = static_cast<int>(file_.read(buffer, static_cast<size_t>(size), position_));
    if (count > 0) position_ += count;
    return count < 0 ? RemoteReader::kFailed : count;
  }
  int64_t size() const { return file_.size(); }
  int64_t position() const { return position_; }
  void seek(int64_t position) { position_ = position; }

 private:
  LocalFile file_;
  int64_t position_ = 0;
};
#endif

template <typename Reader>
int readFrom(void* reader, uint8_t* buffer, int size) {
  const int count = static_cast<Reader*>(reader)->read(buffer, size);
  if (count > 0) return count;
  return count == 0 ? AVERROR_EOF : count == RemoteReader::kInterrupted ? AVERROR_EXIT : AVERROR(EIO);
}

template <typename Reader>
int64_t seekIn(void* opaque, int64_t offset, int whence) {
  Reader& reader = *static_cast<Reader*>(opaque);
  if (whence & AVSEEK_SIZE) {
    const int64_t size = reader.size();
    return size < 0 ? AVERROR(ENOSYS) : size;
  }
  switch (whence & ~AVSEEK_FORCE) {
    case SEEK_SET: break;
    case SEEK_CUR: offset += reader.position(); break;
    default: return AVERROR(EINVAL);
  }
  if (offset < 0) return AVERROR(EINVAL);
  reader.seek(offset);
  return offset;
}

template <typename Reader>
AVIOContext* inputFrom(Reader& reader) {
  auto* buffer = static_cast<unsigned char*>(av_malloc(kInputBuffer));
  return avio_alloc_context(buffer, kInputBuffer, 0, &reader, readFrom<Reader>, nullptr, seekIn<Reader>);
}

}  // namespace

std::string errorText(int error) {
  char text[AV_ERROR_MAX_STRING_SIZE] = {};
  av_strerror(error, text, sizeof text);
  return text;
}

MediaFile::~MediaFile() {
  avformat_close_input(&format_);
  if (input_) av_freep(&input_->buffer);
  avio_context_free(&input_);
}

std::string MediaFile::open(const char* path, int64_t knownDurationMs) {
#ifdef _WIN32
  auto reader = std::make_shared<FileReader>();
  if (const int error = reader->open(path)) return errorText(AVERROR(error));
  input_ = inputFrom(*reader);
  reader_ = std::move(reader);
  format_ = avformat_alloc_context();
  format_->pb = input_;
#endif
  const std::string url = std::string("file:") + path;
  const int result = avformat_open_input(&format_, url.c_str(), nullptr, nullptr);
  return result < 0 ? errorText(result) : findAudio(knownDurationMs);
}

std::string MediaFile::open(RemoteReader& reader) {
  input_ = inputFrom(reader);
  format_ = avformat_alloc_context();
  format_->pb = input_;
  // The name only tells the kind of file.
  const int result = avformat_open_input(&format_, reader.file().path().c_str(), nullptr, nullptr);
  return result < 0 ? errorText(result) : findAudio(reader.file().durationMs());
}

void MediaFile::forgetInterruption() {
  if (!input_) return;
  input_->error = 0;
  input_->eof_reached = 0;
}

std::string MediaFile::findAudio(int64_t knownDurationMs) {
  // Not av_find_best_stream: it skips streams whose header does not tell the sample rate.
  for (unsigned i = 0; i < format_->nb_streams; i++) {
    AVStream* stream = format_->streams[i];
    if (stream->codecpar->codec_type != AVMEDIA_TYPE_AUDIO) continue;
    if (!stream_ || (!(stream_->disposition & AV_DISPOSITION_DEFAULT) && stream->disposition & AV_DISPOSITION_DEFAULT)) {
      stream_ = stream;
    }
  }
  if (!stream_) return "No audio in this file";
  codec_ = avcodec_find_decoder(stream_->codecpar->codec_id);
  if (!codec_) return "Unsupported audio format";
  readFlacHeader(stream_->codecpar);

  audioBytes_ = avio_size(format_->pb) - avio_tell(format_->pb);
  for (unsigned i = 0; i < format_->nb_streams; i++) {
    AVStream* stream = format_->streams[i];
    if (stream == stream_) continue;
    stream->discard = AVDISCARD_ALL;
    // Without a size, FFmpeg reads on to find it, and we have no picture decoders.
    if (stream->codecpar->codec_type == AVMEDIA_TYPE_VIDEO && stream->codecpar->width == 0) {
      stream->codecpar->width = stream->codecpar->height = 1;
      stream->codecpar->format = 0;
    }
  }
  if (needsPackets(stream_, format_)) {
    const int result = avformat_find_stream_info(format_, nullptr);
    if (result < 0) return errorText(result);
    if (!tellsDuration()) betterDuration_ = av_rescale_q(knownDurationMs, {1, 1000}, stream_->time_base);
  }
  return {};
}

/**
 * Adds up the packets of a file without a length, like an MP3 without a Xing header. FFmpeg guesses
 * from the first bitrate, which is far off when it varies.
 */
void MediaFile::measureDuration() {
  betterDuration_ = 0;
  AVPacket* packet = av_packet_alloc();
  while (av_read_frame(format_, packet) >= 0) {
    if (packet->stream_index == stream_->index) betterDuration_ += packet->duration;
    av_packet_unref(packet);
  }
  av_packet_free(&packet);
}

int64_t MediaFile::duration(AVRational timeBase) const {
  int64_t duration = betterDuration_ > 0 ? betterDuration_ : stream_->duration;
  if (duration <= 0) return std::max<int64_t>(0, av_rescale_q(format_->duration, AV_TIME_BASE_Q, timeBase));
  // These two count what the encoder put before the first sample.
  if (stream_->codecpar->codec_id == AV_CODEC_ID_OPUS) {
    duration -= av_rescale_q(stream_->codecpar->initial_padding, {1, 48'000}, stream_->time_base);
  } else if (strncmp(format_->iformat->name, "mov", 3) == 0 && stream_->start_time > 0) {
    duration -= stream_->start_time;
  }
  return av_rescale_q(duration, stream_->time_base, timeBase);
}

}  // namespace pixelplayer
