#pragma once

#include <jni.h>

#include <cstdint>
#include <cstdio>
#include <mutex>

// The counterpart of tools/trial.mm, with the functions of Trial.kt: numbers many times a second,
// and a wheel, a pointer and a window that the app moves by itself when it is measured. Writes the
// lines that tools/report.py reads:
//
//     S time footprint graphics malloc dirty swapped cpu    20 times a second, bytes and microseconds
//     F time                                                a frame that was given to the system
//     M time name                                           a mark of Trial.kt
//     T thread:id microseconds                              threads at the last mark

#define TRIAL(type, name) extern "C" JNIEXPORT type JNICALL Java_com_pixel_player_desktop_TrialNative_##name

namespace trial {

struct Sample {
  uint64_t footprint = 0, graphics = 0, heap = 0, dirty = 0, swapped = 0;
  /** Of the whole process without the thread that asks. */
  int64_t cpuMicros = 0;
};

// What each system has for it.
double now();
Sample sample();
void writeThreads();
void prepare();

inline FILE* out;
inline std::mutex lock;

template <typename... Values>
void write(const char* format, Values... values) {
  const std::lock_guard<std::mutex> guard(lock);
  if (out) fprintf(out, format, values...);
}

/** A name without the spaces that separate the fields. */
void writeThread(const char* name, unsigned long id, int64_t micros);

/** Points that the two fingers move for one line of a wheel. */
constexpr double kPointsPerLine = 40;

}  // namespace trial
