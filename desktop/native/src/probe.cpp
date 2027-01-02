#include "probe.h"

#include <cctype>
#include <cstring>

#include "media_file.h"

namespace pixelplayer {

namespace {

const AVPacket* findCover(const AVFormatContext* format) {
  const AVPacket* first = nullptr;
  for (unsigned i = 0; i < format->nb_streams; i++) {
    const AVStream* stream = format->streams[i];
    if (!(stream->disposition & AV_DISPOSITION_ATTACHED_PIC) || stream->attached_pic.size <= 0) continue;
    const AVCodecID codec = stream->codecpar->codec_id;
    if (codec != AV_CODEC_ID_MJPEG && codec != AV_CODEC_ID_PNG && codec != AV_CODEC_ID_WEBP) continue;
    const AVDictionaryEntry* kind = av_dict_get(stream->metadata, "comment", nullptr, 0);
    if (kind && strcmp(kind->value, "Cover (front)") == 0) return &stream->attached_pic;
    if (!first) first = &stream->attached_pic;
  }
  return first;
}

void addTags(const AVDictionary* from, ProbeResult& result) {
  const AVDictionaryEntry* entry = nullptr;
  while ((entry = av_dict_iterate(from, entry))) {
    std::string key = entry->key;
    for (char& c : key) c = static_cast<char>(tolower(static_cast<unsigned char>(c)));
    result.tags.emplace_back(std::move(key), entry->value);
  }
}

std::string codecName(const AVFormatContext* format, const AVCodecParameters* audio) {
  switch (audio->codec_id) {
    case AV_CODEC_ID_FLAC: return "FLAC";
    case AV_CODEC_ID_ALAC: return "ALAC";
    case AV_CODEC_ID_AAC:
      return audio->profile == AV_PROFILE_AAC_HE || audio->profile == AV_PROFILE_AAC_HE_V2 ? "HE-AAC" : "AAC";
    case AV_CODEC_ID_MP3: return "MP3";
    case AV_CODEC_ID_OPUS: return "Opus";
    case AV_CODEC_ID_VORBIS: return "Vorbis";
    case AV_CODEC_ID_WAVPACK: return "WavPack";
    case AV_CODEC_ID_APE: return "APE";
    default: return strcmp(format->iformat->name, "aiff") == 0 ? "AIFF" : "WAV";
  }
}

bool isLossy(AVCodecID codec) {
  const AVCodecDescriptor* descriptor = avcodec_descriptor_get(codec);
  return descriptor && !(descriptor->props & AV_CODEC_PROP_LOSSLESS);
}

}  // namespace

bool probe(const char* path, ProbeResult& result) {
  MediaFile file;
  if (!file.open(path).empty()) return false;
  if (!file.tellsDuration()) file.measureDuration();
  const AVCodecParameters* audio = file.stream()->codecpar;
  result.durationMs = file.duration({1, 1000});
  result.sampleRate = audio->sample_rate;
  result.channels = audio->ch_layout.nb_channels;
  if (!isLossy(audio->codec_id)) {
    result.bitDepth = audio->bits_per_raw_sample > 0 ? audio->bits_per_raw_sample : audio->bits_per_coded_sample;
  }
  if (audio->bit_rate > 0) {
    result.bitrateKbps = static_cast<int>((audio->bit_rate + 500) / 1000);
  } else if (result.durationMs > 0) {
    result.bitrateKbps = static_cast<int>(file.audioBytes() * 8 / result.durationMs);
  }
  result.hasCover = findCover(file.format()) != nullptr;
  result.codec = codecName(file.format(), audio);
  // The tags of a picture stream describe the picture: a title "cover" is not the song's.
  addTags(file.format()->metadata, result);
  addTags(file.stream()->metadata, result);
  return true;
}

std::vector<uint8_t> readCover(const char* path) {
  MediaFile file;
  if (!file.open(path).empty()) return {};
  const AVPacket* cover = findCover(file.format());
  if (!cover) return {};
  return {cover->data, cover->data + cover->size};
}

}  // namespace pixelplayer
