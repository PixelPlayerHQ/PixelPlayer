#include <jni.h>
#include <langinfo.h>
#include <locale.h>
#include <malloc.h>
#include <time.h>

#include <algorithm>
#include <atomic>
#include <cstdlib>
#include <cstring>
#include <string>

#include "jni_util.h"
#include "platform.h"
#include "portal.h"
#include "time_text.h"

// The few things the app asks the desktop for that Nucleus has no function for.

#define SYSTEM(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_SystemBridge_##name

namespace {

using namespace pixelplayer;

jbyteArray bytes(JNIEnv* env, const std::string& text) { return toJava(env, {text.begin(), text.end()}); }

jbyteArray pathFrom(JNIEnv* env, Dialog dialog, const std::string& title, const std::string& name = {}) {
  const auto path = portalDialog(dialog, title, name);
  return path ? bytes(env, *path) : nullptr;
}

/** "sr_RS.UTF-8@latin" as "sr-Latn-RS". Empty for the locale without a language. */
std::string tagOf(const std::string& locale) {
  std::string tag = locale.substr(0, locale.find_first_of(".@"));
  if (tag == "C" || tag == "POSIX") return {};
  for (char& c : tag) c = c == '_' ? '-' : c;
  if (locale.find("@latin") != std::string::npos) tag.insert(std::min(tag.find('-'), tag.size()), "-Latn");
  return tag;
}

const char* variable(const char* name) {
  const char* value = getenv(name);
  return value && *value ? value : nullptr;
}

bool askFor24Hours() {
  // The settings of GNOME have an answer on every desktop, but only mean something on this one.
  const char* desktop = variable("XDG_CURRENT_DESKTOP");
  if (desktop && (strstr(desktop, "GNOME") || strstr(desktop, "Unity"))) {
    if (const auto format = portalSetting("org.gnome.desktop.interface", "clock-format")) return *format != "12h";
  }
  const locale_t locale = newlocale(LC_TIME_MASK, "", nullptr);
  if (!locale) return true;
  const char* format = nl_langinfo_l(T_FMT, locale);
  const bool has12Hours = strstr(format, "%r") || strstr(format, "%I") || strstr(format, "%l") || strstr(format, "%p");
  freelocale(locale);
  return !has12Hours;
}

/** Asked by what draws, so the answer stays for a while. */
bool has24Hours() {
  constexpr int64_t kFreshNs = 60'000'000'000;
  static std::atomic<int64_t> askedAtNs{-kFreshNs};
  static std::atomic<bool> answer{true};
  const int64_t now = nowNs();
  if (now - askedAtNs.load(std::memory_order_acquire) > kFreshNs) {
    answer.store(askFor24Hours(), std::memory_order_relaxed);
    askedAtNs.store(now, std::memory_order_release);
  }
  return answer.load(std::memory_order_relaxed);
}

}  // namespace

extern "C" {

/** In the settings of accessibility, or by switching the animations off. */
SYSTEM(jboolean, isMotionReduced)(JNIEnv*, jclass) {
  const auto factor = portalSetting("org.kde.kdeglobals.KDE", "AnimationDurationFactor");
  return portalSetting("org.freedesktop.appearance", "reduced-motion") == "1" ||
         portalSetting("org.gnome.desktop.interface", "enable-animations") == "0" || (factor && atof(factor->c_str()) == 0);
}

/** The languages of the session, the first one first, one in each line. */
SYSTEM(jbyteArray, languages)(JNIEnv* env, jclass) {
  const char* locale = variable("LC_ALL");
  if (!locale) locale = variable("LC_MESSAGES");
  if (!locale) locale = variable("LANG");
  const std::string last = locale ? tagOf(locale) : "";
  std::string tags;
  const auto add = [&tags](const std::string& tag) {
    if (!tag.empty()) tags += (tags.empty() ? "" : "\n") + tag;
  };
  // As gettext reads them: the list counts only when there is a language at all.
  const char* list = last.empty() ? nullptr : variable("LANGUAGE");
  for (const char* at = list; at && *at;) {
    const size_t length = strcspn(at, ":");
    add(tagOf(std::string(at, length)));
    at += length + (at[length] ? 1 : 0);
  }
  add(last);
  return bytes(env, tags.empty() ? "en" : tags);
}

/** The time of day at [ms] since 1970 in [language], with 12 or 24 hours as the system shows it. */
SYSTEM(jbyteArray, timeOfDay)(JNIEnv* env, jclass, jlong ms, jbyteArray language) {
  const time_t seconds = ms / 1000;
  tm local;
  // Also after a journey.
  tzset();
  localtime_r(&seconds, &local);
  return bytes(env, timeText(local.tm_hour, local.tm_min, has24Hours(), fromJava(env, language)));
}

/** The dialog of the desktop for one folder, called [message]. Null when it was cancelled. */
SYSTEM(jbyteArray, chooseFolder)(JNIEnv* env, jclass, jbyteArray message) { return pathFrom(env, Dialog::kFolder, fromJava(env, message)); }

/** The same for one M3U file. */
SYSTEM(jbyteArray, choosePlaylist)(JNIEnv* env, jclass, jbyteArray message) {
  return pathFrom(env, Dialog::kOpenPlaylist, fromJava(env, message));
}

/** The same for where to save one that is called [name] at first. The dialog asks before it replaces a file. */
SYSTEM(jbyteArray, choosePlaylistTarget)(JNIEnv* env, jclass, jbyteArray name) {
  return pathFrom(env, Dialog::kSavePlaylist, "PixelPlayer", fromJava(env, name));
}

/** What is taken from the heap of the C library now: most of it are the pictures of Skia. */
JNIEXPORT jlong JNICALL Java_com_pixel_player_desktop_Graphics_heapBytes(JNIEnv*, jclass) {
  const struct mallinfo2 heap = mallinfo2();
  return static_cast<jlong>(heap.uordblks + heap.hblkhd);
}

}  // extern "C"
