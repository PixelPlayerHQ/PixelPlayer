#pragma once

#include <jni.h>

#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

// Only primitives and byte arrays cross: a native image then needs no list of classes for JNI, and
// text stays UTF-8, which JNI's own strings are not.

namespace pixelplayer {

/** Little-endian values one after the other; text as its length and UTF-8 bytes. Read by NativeReader in NativeBridge.kt. */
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

inline jbyteArray toJava(JNIEnv* env, const std::vector<uint8_t>& data) {
  const auto size = static_cast<jsize>(data.size());
  jbyteArray array = env->NewByteArray(size);
  if (array) env->SetByteArrayRegion(array, 0, size, reinterpret_cast<const jbyte*>(data.data()));
  return array;
}

inline std::string fromJava(JNIEnv* env, jbyteArray array) {
  std::string text(static_cast<size_t>(env->GetArrayLength(array)), '\0');
  env->GetByteArrayRegion(array, 0, static_cast<jsize>(text.size()), reinterpret_cast<jbyte*>(text.data()));
  return text;
}

/** Objects that Kotlin knows by a number. One that was given back is not found any more, which is harmless. */
template <typename T>
class Registry {
 public:
  int64_t add(std::shared_ptr<T> item) {
    const std::lock_guard<std::mutex> lock(mutex_);
    items_[++last_] = std::move(item);
    return last_;
  }

  std::shared_ptr<T> find(int64_t id) {
    const std::lock_guard<std::mutex> lock(mutex_);
    const auto found = items_.find(id);
    return found == items_.end() ? nullptr : found->second;
  }

  /** The item outlives the lock: what its end leads to may come back here. */
  std::shared_ptr<T> remove(int64_t id) {
    const std::lock_guard<std::mutex> lock(mutex_);
    const auto found = items_.find(id);
    if (found == items_.end()) return nullptr;
    std::shared_ptr<T> item = std::move(found->second);
    items_.erase(found);
    return item;
  }

 private:
  std::mutex mutex_;
  std::unordered_map<int64_t, std::shared_ptr<T>> items_;
  int64_t last_ = 0;
};

}  // namespace pixelplayer
