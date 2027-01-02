#include <jni.h>

#include <cstring>
#include <string>
#include <vector>

#include "probe.h"

// Only primitives and byte arrays cross: a native image then needs no list of classes for JNI, and
// text stays UTF-8, which JNI's own strings are not.

namespace {

/** Little-endian values one after the other; text as its length and UTF-8 bytes. Read by NativeReader.kt. */
class Writer {
 public:
  template <typename T>
  Writer& put(T value) {
    const auto* bytes = reinterpret_cast<const uint8_t*>(&value);
    data_.insert(data_.end(), bytes, bytes + sizeof value);
    return *this;
  }

  Writer& put(const std::string& text) {
    put(static_cast<int32_t>(text.size()));
    data_.insert(data_.end(), text.begin(), text.end());
    return *this;
  }

  const std::vector<uint8_t>& data() const { return data_; }

 private:
  std::vector<uint8_t> data_;
};

jbyteArray toJava(JNIEnv* env, const std::vector<uint8_t>& data) {
  const auto size = static_cast<jsize>(data.size());
  jbyteArray array = env->NewByteArray(size);
  if (array) env->SetByteArrayRegion(array, 0, size, reinterpret_cast<const jbyte*>(data.data()));
  return array;
}

std::string fromJava(JNIEnv* env, jbyteArray array) {
  std::string text(static_cast<size_t>(env->GetArrayLength(array)), '\0');
  env->GetByteArrayRegion(array, 0, static_cast<jsize>(text.size()), reinterpret_cast<jbyte*>(text.data()));
  return text;
}

}  // namespace

extern "C" {

JNIEXPORT jbyteArray JNICALL Java_com_pixel_player_desktop_engine_NativeBridge_probe(
    JNIEnv* env, jclass, jbyteArray path) {
  pixelplayer::ProbeResult result;
  if (!pixelplayer::probe(fromJava(env, path).c_str(), result)) return nullptr;
  Writer writer;
  writer.put<int64_t>(result.durationMs)
      .put<int32_t>(result.sampleRate)
      .put<int32_t>(result.bitDepth)
      .put<int32_t>(result.bitrateKbps)
      .put<int32_t>(result.channels)
      .put<int32_t>(result.hasCover)
      .put(result.codec)
      .put(static_cast<int32_t>(result.tags.size()));
  for (const auto& [key, value] : result.tags) writer.put(key).put(value);
  return toJava(env, writer.data());
}

JNIEXPORT jbyteArray JNICALL Java_com_pixel_player_desktop_engine_NativeBridge_cover(
    JNIEnv* env, jclass, jbyteArray path) {
  const std::vector<uint8_t> cover = pixelplayer::readCover(fromJava(env, path).c_str());
  return cover.empty() ? nullptr : toJava(env, cover);
}

}  // extern "C"
