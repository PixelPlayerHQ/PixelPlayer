#pragma once

#include <cstdint>
#include <string>
#include <utility>
#include <vector>

namespace pixelplayer {

struct ProbeResult {
  int64_t durationMs = 0;
  int sampleRate = 0;
  int bitDepth = 0;
  int bitrateKbps = 0;
  int channels = 0;
  bool hasCover = false;
  std::string codec;
  std::vector<std::pair<std::string, std::string>> tags;
};

bool probe(const char* path, ProbeResult& result);

/** The front cover, or else the first picture. Empty when there is none in a format that the app shows. */
std::vector<uint8_t> readCover(const char* path);

}  // namespace pixelplayer
