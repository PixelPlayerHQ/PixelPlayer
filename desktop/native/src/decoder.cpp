#include "decoder.h"

#include <algorithm>
#include <cmath>
#include <cstring>

extern "C" {
#include <libavutil/opt.h>
}

namespace pixelplayer {

namespace {

const AVChannelLayout kStereo = AV_CHANNEL_LAYOUT_STEREO;

/** A lossy frame only decodes right with what comes before it: MP3's bit reservoir, AAC's SBR, Opus's prediction. */
constexpr int64_t kSeekMarginMs = 300;

/** What lies outside is a damaged header, or would take gigabytes to convert. */
constexpr int kMinRate = 1'000, kMaxRate = 1 << 20;
/** 120 dB over full scale. */
constexpr float kLoudest = 1e6f;
/** More than any real piece of a song becomes at once. */
constexpr int kMaxConverted = 1 << 22;

/** Returns how many frames came out into [samples], negative if that is not possible. */
int convertAll(SwrContext* context, const uint8_t** input, int frames, std::vector<float>& samples) {
  if (!context) return AVERROR(EINVAL);
  const int capacity = swr_get_out_samples(context, frames);
  if (capacity < 0 || capacity > kMaxConverted) return AVERROR(EINVAL);
  if (samples.size() < static_cast<size_t>(capacity) * 2) samples.resize(static_cast<size_t>(capacity) * 2);
  auto* output = reinterpret_cast<uint8_t*>(samples.data());
  return swr_convert(context, &output, capacity, input, frames);
}

/**
 * Files with floating-point samples can hold anything. What is no number, or so loud that it becomes
 * none, would stay in the resampler and the equalizer and spoil everything after it.
 */
void silenceImpossible(float* samples, int count) {
  for (int i = 0; i < count; i++) {
    if (!(std::abs(samples[i]) <= kLoudest)) samples[i] = 0;
  }
}

}  // namespace

Decoder::~Decoder() {
  avcodec_free_context(&codec_);
  av_packet_free(&packet_);
  av_frame_free(&frame_);
  swr_free(&converter_);
  av_channel_layout_uninit(&layout_);
}

std::string Decoder::open(const char* path, int64_t knownDurationMs) {
  const std::string error = file_.open(path, knownDurationMs);
  return error.empty() ? start() : error;
}

std::string Decoder::open(RemoteReader& reader) {
  const std::string error = file_.open(reader);
  return error.empty() ? start() : error;
}

std::string Decoder::start() {
  codec_ = avcodec_alloc_context3(file_.codec());
  packet_ = av_packet_alloc();
  frame_ = av_frame_alloc();
  avcodec_parameters_to_context(codec_, file_.stream()->codecpar);
  codec_->pkt_timebase = file_.stream()->time_base;
  codec_->thread_count = 1;
  const int result = avcodec_open2(codec_, file_.codec(), nullptr);
  if (result < 0) return errorText(result);

  // Only the first frame tells the real rate of every format.
  if (!decodeFrame()) return "No audio in this file";
  rate_ = frame_->sample_rate;
  if (rate_ < kMinRate || rate_ > kMaxRate) return "Unsupported sample rate";
  firstPts_ = frame_->pts;
  totalFrames_ = file_.duration({1, rate_});
  isOgg_ = strcmp(file_.format()->iformat->name, "ogg") == 0;
  isEndKnown_ = totalFrames_ > 0 && file_.tellsDuration();
  pending_ = convert();
  return {};
}

bool Decoder::decodeFrame() {
  bool isDraining = false;
  for (;;) {
    const int lastFrames = frame_->nb_samples;
    const int result = avcodec_receive_frame(codec_, frame_);
    if (result == 0) {
      if (frame_->nb_samples <= 0) continue;
      if (frame_->pts == AV_NOPTS_VALUE) {
        framePosition_ += lastFrames;
      } else if (firstPts_ != AV_NOPTS_VALUE) {
        framePosition_ = av_rescale_q(frame_->pts - firstPts_, file_.stream()->time_base, {1, rate_});
        isPositionKnown_ = true;
      }
      if (isOgg_ && isEndKnown_ && isPositionKnown_) {
        // FFmpeg only trims the end when it read everything before it.
        const int64_t left = totalFrames_ - framePosition_;
        if (left <= 0) continue;
        frame_->nb_samples = static_cast<int>(std::min<int64_t>(frame_->nb_samples, left));
      }
      return true;
    }
    if (result == AVERROR_EOF || isDraining) return false;
    if (av_read_frame(file_.format(), packet_) < 0) {
      isDraining = true;
      avcodec_send_packet(codec_, nullptr);
      continue;
    }
    if (packet_->stream_index == file_.stream()->index) avcodec_send_packet(codec_, packet_);
    av_packet_unref(packet_);
  }
}

void Decoder::configureConverter() {
  swr_free(&converter_);
  AVChannelLayout input = {};
  if (frame_->ch_layout.order == AV_CHANNEL_ORDER_UNSPEC) {
    av_channel_layout_default(&input, frame_->ch_layout.nb_channels);
  } else {
    av_channel_layout_copy(&input, &frame_->ch_layout);
  }
  if (swr_alloc_set_opts2(&converter_, &kStereo, AV_SAMPLE_FMT_FLT, rate_, &input,
                          static_cast<AVSampleFormat>(frame_->format), frame_->sample_rate, 0, nullptr) >= 0) {
    av_opt_set_double(converter_, "rematrix_maxval", 1.0, 0);
    if (input.nb_channels == 1) {
      // Both sides as they are; FFmpeg would take 3 dB off.
      const double matrix[2] = {1.0, 1.0};
      swr_set_matrix(converter_, matrix, 1);
    }
    if (swr_init(converter_) < 0) swr_free(&converter_);
  }
  av_channel_layout_uninit(&input);
  format_ = frame_->format;
  inputRate_ = frame_->sample_rate;
  av_channel_layout_copy(&layout_, &frame_->ch_layout);
}

Span Decoder::convert() {
  if (format_ != frame_->format || inputRate_ != frame_->sample_rate ||
      av_channel_layout_compare(&layout_, &frame_->ch_layout) != 0) {
    configureConverter();
  }
  const int frames = convertAll(converter_, const_cast<const uint8_t**>(frame_->extended_data), frame_->nb_samples, samples_);
  const AVSampleFormat format = av_get_packed_sample_fmt(static_cast<AVSampleFormat>(format_));
  if (format == AV_SAMPLE_FMT_FLT || format == AV_SAMPLE_FMT_DBL) silenceImpossible(samples_.data(), frames * 2);
  return {samples_.data(), std::max(0, frames)};
}

bool Decoder::seekWithMargin(int64_t frame, int64_t margin) {
  AVFormatContext* format = file_.format();
  const int stream = file_.stream()->index;
  const AVRational timeBase = file_.stream()->time_base;
  const int64_t start = firstPts_ == AV_NOPTS_VALUE ? 0 : firstPts_;
  const bool isFromStart = frame <= margin;
  // Before the first sample, where the packets are that only prepare the codec. Not every format takes that.
  const int64_t target = start + av_rescale_q(frame - margin, {1, rate_}, timeBase);
  if (av_seek_frame(format, stream, target, AVSEEK_FLAG_BACKWARD) < 0 &&
      av_seek_frame(format, stream, std::max<int64_t>(0, target), AVSEEK_FLAG_BACKWARD) < 0) {
    return false;
  }
  avcodec_flush_buffers(codec_);
  av_frame_unref(frame_);
  framePosition_ = 0;
  isPositionKnown_ = isFromStart;
  while (decodeFrame()) {
    if (!isPositionKnown_) continue;
    if (framePosition_ > frame) return false;
    const int64_t skipped = frame - framePosition_;
    if (skipped >= frame_->nb_samples) continue;
    pending_ = convert();
    const int offset = static_cast<int>(std::min<int64_t>(skipped, pending_.frames));
    pending_ = {pending_.samples + offset * 2, pending_.frames - offset};
    return true;
  }
  return isPositionKnown_;
}

void Decoder::seek(int64_t frame) {
  file_.forgetInterruption();
  pending_ = {};
  frame = std::max<int64_t>(0, frame);
  int64_t margin = rate_ * kSeekMarginMs / 1000;
  // The last Ogg page tells where the song ends, not where the page does.
  if (isOgg_ && frame > totalFrames_ - rate_ * 2) margin += rate_ * 2;
  // FFmpeg gets the position of FLAC in Ogg wrong after a jump.
  const bool canJump = !isOgg_ || codec_->codec_id != AV_CODEC_ID_FLAC;
  // An index can point too late, so take a longer run-up then, at last from the start of the file.
  if (canJump && (seekWithMargin(frame, margin) || seekWithMargin(frame, margin + rate_ * 5))) return;
  seekWithMargin(frame, frame + margin);
}

Span Decoder::read() {
  while (pending_.frames == 0) {
    if (!decodeFrame()) return {};
    pending_ = convert();
  }
  const Span result = pending_;
  pending_ = {};
  return result;
}

Resampler::Resampler(int from, int to) : inputRate_(from) {
  if (swr_alloc_set_opts2(&context_, &kStereo, AV_SAMPLE_FMT_FLT, to, &kStereo, AV_SAMPLE_FMT_FLT, from, 0, nullptr) < 0) return;
  // Twice the default length: the treble up to 20 kHz stays, what lies above the new limit goes.
  av_opt_set_int(context_, "filter_size", 64, 0);
  if (swr_init(context_) < 0) swr_free(&context_);
}

bool Resampler::run(const float* input, int frames, Span& output) {
  auto* data = reinterpret_cast<const uint8_t*>(input);
  const int converted = convertAll(context_, input ? &data : nullptr, frames, samples_);
  output = {samples_.data(), std::max(0, converted)};
  return converted >= 0;
}

}  // namespace pixelplayer
