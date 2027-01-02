#include <jni.h>

#include <algorithm>
#include <string>
#include <vector>

#include "engine.h"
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

pixelplayer::Engine& engine(jlong handle) { return *reinterpret_cast<pixelplayer::Engine*>(handle); }

void putDevice(Writer& writer, const pixelplayer::Output::Device& device) {
  writer.put(device.id).put(device.name).put<int32_t>(device.isDefault);
}

}  // namespace

#define ENGINE(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_engine_NativeBridge_##name

extern "C" {

ENGINE(jbyteArray, probe)(JNIEnv* env, jclass, jbyteArray path) {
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

ENGINE(jbyteArray, cover)(JNIEnv* env, jclass, jbyteArray path) {
  const std::vector<uint8_t> cover = pixelplayer::readCover(fromJava(env, path).c_str());
  return cover.empty() ? nullptr : toJava(env, cover);
}

ENGINE(jlong, open)(JNIEnv*, jclass, jboolean isSilent) {
  auto output = isSilent ? pixelplayer::makeNullOutput() : pixelplayer::makeSystemOutput();
  return reinterpret_cast<jlong>(new pixelplayer::Engine(std::move(output)));
}

ENGINE(jlong, openOffline)(JNIEnv*, jclass, jint sampleRate) {
  return reinterpret_cast<jlong>(new pixelplayer::Engine(sampleRate));
}

/** Ends the threads and a waiting nextEvent(). The handle stays valid until free(). */
ENGINE(void, close)(JNIEnv*, jclass, jlong handle) { engine(handle).close(); }

ENGINE(void, free)(JNIEnv*, jclass, jlong handle) { delete &engine(handle); }

ENGINE(void, play)(JNIEnv* env, jclass, jlong handle, jlong token, jbyteArray path, jfloat gainDb, jlong startMs, jboolean isPaused) {
  engine(handle).play({token, fromJava(env, path), gainDb}, startMs, isPaused);
}

/** Without a path, nothing is next. */
ENGINE(void, setNext)(JNIEnv* env, jclass, jlong handle, jlong token, jbyteArray path, jfloat gainDb) {
  std::optional<pixelplayer::Source> source;
  if (path) source = {token, fromJava(env, path), gainDb};
  engine(handle).setNext(std::move(source));
}

ENGINE(void, setPlaying)(JNIEnv*, jclass, jlong handle, jboolean isPlaying) { engine(handle).setPlaying(isPlaying); }

ENGINE(void, stop)(JNIEnv*, jclass, jlong handle) { engine(handle).stop(); }

ENGINE(void, seek)(JNIEnv*, jclass, jlong handle, jlong ms) { engine(handle).seek(ms); }

ENGINE(void, update)(JNIEnv* env, jclass, jlong handle, jfloat volume, jint crossfadeMs, jboolean isEqualizerEnabled, jfloat preampDb, jfloatArray bandsDb) {
  pixelplayer::Settings settings;
  settings.volume = volume;
  settings.crossfadeMs = crossfadeMs;
  settings.equalizer.isEnabled = isEqualizerEnabled;
  settings.equalizer.preampDb = preampDb;
  jfloat bands[pixelplayer::kBandCount] = {};
  env->GetFloatArrayRegion(bandsDb, 0, pixelplayer::kBandCount, bands);
  std::copy(std::begin(bands), std::end(bands), settings.equalizer.bandsDb.begin());
  engine(handle).update(settings);
}

ENGINE(void, selectOutput)(JNIEnv* env, jclass, jlong handle, jbyteArray deviceId) {
  engine(handle).selectOutput(fromJava(env, deviceId));
}

ENGINE(jlong, position)(JNIEnv*, jclass, jlong handle) { return engine(handle).positionMs(); }

ENGINE(jbyteArray, devices)(JNIEnv* env, jclass, jlong handle) {
  const auto devices = engine(handle).devices();
  Writer writer;
  writer.put(static_cast<int32_t>(devices.size()));
  for (const auto& device : devices) putDevice(writer, device);
  return toJava(env, writer.data());
}

/** Null when there is none, or once the engine is closed. */
ENGINE(jbyteArray, nextEvent)(JNIEnv* env, jclass, jlong handle, jboolean isWaiting) {
  const auto event = engine(handle).nextEvent(isWaiting);
  if (!event) return nullptr;
  Writer writer;
  writer.put<int32_t>(event->kind).put(event->token).put(event->durationMs).put<int32_t>(event->isPlaying).put(event->message);
  writer.put<int32_t>(event->device.has_value());
  if (event->device) putDevice(writer, *event->device);
  return toJava(env, writer.data());
}

/** Offline only: the next frames, interleaved stereo. */
ENGINE(void, render)(JNIEnv* env, jclass, jlong handle, jfloatArray output) {
  std::vector<float> samples(static_cast<size_t>(env->GetArrayLength(output)));
  engine(handle).render(samples.data(), static_cast<int>(samples.size() / 2));
  env->SetFloatArrayRegion(output, 0, static_cast<jsize>(samples.size()), samples.data());
}

}  // extern "C"
