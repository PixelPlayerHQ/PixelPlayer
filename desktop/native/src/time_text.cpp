#include "time_text.h"

#include <cstdio>

namespace pixelplayer {

namespace {

// From the CLDR, as all systems have them.

struct Format {
  const char* language;
  /** printf formats: hour and minute, and for 12 hours the half of the day before or after them. */
  const char* of24;
  const char* of12;
  bool isHalfFirst;
  const char* am;
  const char* pm;
};

constexpr Format kFormats[] = {
    {"id", "%02d.%02d", "%d.%02d\u202f%s", false, "AM", "PM"},
    {"cs", "%d:%02d", "%d:%02d\u202f%s", false, "dop.", "odp."},
    {"es", "%d:%02d", "%d:%02d\u202f%s", false, "a.\u202fm.", "p.\u202fm."},
    {"nb", "%02d:%02d", "%d:%02d\u202f%s", false, "am", "pm"},
    {"sk", "%d:%02d", "%d:%02d\u202f%s", false, "AM", "PM"},
    {"vi", "%02d:%02d", "%d:%02d\u202f%s", false, "SA", "CH"},
    {"tr", "%02d:%02d", "%s\u202f%d:%02d", true, "ÖÖ", "ÖS"},
    {"ar", "%02d:%02d", "%d:%02d\u00a0%s", false, "ص", "م"},
    {"ko", "%02d:%02d", "%s %d:%02d", true, "오전", "오후"},
    {"zh", "%02d:%02d", "%s%d:%02d", true, nullptr, nullptr},
    // And everything else.
    {"", "%02d:%02d", "%d:%02d\u202f%s", false, "AM", "PM"},
};

/** Chinese divides the day into more than two parts. */
const char* partOfDay(int hour) {
  return hour < 5 ? "凌晨" : hour < 8 ? "早上" : hour < 12 ? "上午" : hour < 13 ? "中午" : hour < 19 ? "下午" : "晚上";
}

}  // namespace

std::string timeText(int hour, int minute, bool has24Hours, const std::string& language) {
  const Format* format = kFormats;
  while (*format->language && language.compare(0, 2, format->language) != 0) format++;
  char text[32];
  const int hour12 = (hour + 11) % 12 + 1;
  const char* half = !format->am ? partOfDay(hour) : hour < 12 ? format->am : format->pm;
#pragma clang diagnostic ignored "-Wformat-nonliteral"
  if (has24Hours) {
    snprintf(text, sizeof text, format->of24, hour, minute);
  } else if (format->isHalfFirst) {
    snprintf(text, sizeof text, format->of12, half, hour12, minute);
  } else {
    snprintf(text, sizeof text, format->of12, hour12, minute, half);
  }
  return text;
}

}  // namespace pixelplayer
