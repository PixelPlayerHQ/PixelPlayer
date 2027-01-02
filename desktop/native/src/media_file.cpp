#include "media_file.h"

#include <algorithm>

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

}  // namespace

std::string errorText(int error) {
  char text[AV_ERROR_MAX_STRING_SIZE] = {};
  av_strerror(error, text, sizeof text);
  return text;
}

std::string MediaFile::open(const char* path) {
  const std::string url = std::string("file:") + path;
  int result = avformat_open_input(&format_, url.c_str(), nullptr, nullptr);
  if (result < 0) return errorText(result);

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
    result = avformat_find_stream_info(format_, nullptr);
    if (result < 0) return errorText(result);
  }
  return {};
}

int64_t MediaFile::durationMs() const {
  if (stream_->duration > 0) return av_rescale_q(stream_->duration, stream_->time_base, {1, 1000});
  return std::max<int64_t>(0, av_rescale(format_->duration, 1000, AV_TIME_BASE));
}

}  // namespace pixelplayer
