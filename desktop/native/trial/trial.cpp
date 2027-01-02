#include "trial.h"

#include <chrono>
#include <string>
#include <thread>

namespace trial {

void writeThread(const char* name, unsigned long id, int64_t micros) {
  std::string word = *name ? name : "other";
  for (char& c : word) c = c == ' ' ? '_' : c;
  write("T %s:%lu %lld\n", word.c_str(), id, static_cast<long long>(micros));
}

}  // namespace trial

TRIAL(void, start)(JNIEnv* env, jclass, jstring path) {
  const char* name = env->GetStringUTFChars(path, nullptr);
  {
    const std::lock_guard<std::mutex> guard(trial::lock);
    trial::out = fopen(name, "w");
  }
  env->ReleaseStringUTFChars(path, name);
  trial::prepare();
  std::thread([] {
    for (;;) {
      const trial::Sample s = trial::sample();
      const auto number = [](uint64_t value) { return static_cast<unsigned long long>(value); };
      trial::write("S %.4f %llu %llu %llu %llu %llu %lld\n", trial::now(), number(s.footprint), number(s.graphics), number(s.heap), number(s.dirty),
                   number(s.swapped), static_cast<long long>(s.cpuMicros));
      std::this_thread::sleep_for(std::chrono::milliseconds(50));
    }
  }).detach();
}

TRIAL(void, mark)(JNIEnv* env, jclass, jstring name) {
  const char* text = env->GetStringUTFChars(name, nullptr);
  trial::write("M %.4f %s\n", trial::now(), text);
  env->ReleaseStringUTFChars(name, text);
  trial::writeThreads();
  const std::lock_guard<std::mutex> guard(trial::lock);
  if (trial::out) fflush(trial::out);
}
