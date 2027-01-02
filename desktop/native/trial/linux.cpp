#include <dirent.h>
#include <dlfcn.h>
#include <gtk/gtk.h>
#include <malloc.h>
#include <sys/resource.h>
#include <time.h>
#include <unistd.h>

#include <cmath>
#include <cstdlib>
#include <cstring>
#include <functional>
#include <map>
#include <string>
#include <utility>

#include "trial.h"

// GTK gets the events as if they came from the system, so this works on X11 and on Wayland, without
// touching the real pointer. Frames are only counted when this library is also in LD_PRELOAD.

namespace {

/** Runs [action] where GTK lives. */
void onMainThread(std::function<void()> action) {
  g_idle_add_full(G_PRIORITY_HIGH, [](void* data) -> gboolean {
    (*static_cast<std::function<void()>*>(data))();
    return G_SOURCE_REMOVE;
  }, new std::function<void()>(std::move(action)), [](void* data) { delete static_cast<std::function<void()>*>(data); });
}

/** The window of the app, which is the largest one. */
GtkWidget* window() {
  GtkWidget* largest = nullptr;
  int area = 0;
  GList* all = gtk_window_list_toplevels();
  for (const GList* one = all; one; one = one->next) {
    auto* widget = GTK_WIDGET(one->data);
    const int size = gtk_widget_get_allocated_width(widget) * gtk_widget_get_allocated_height(widget);
    if (gtk_widget_get_realized(widget) && size > area) {
      largest = widget;
      area = size;
    }
  }
  g_list_free(all);
  return largest;
}

/** Gives [event] to what is at these fractions of the window, or so many points above its lower edge if [y] is negative. */
template <typename Event>
void send(GdkEventType type, double x, double y, const std::function<void(Event&)>& fill) {
  GtkWidget* widget = window();
  if (!widget) return;
  const int height = gtk_widget_get_allocated_height(widget);
  GdkWindow* surface = gtk_widget_get_window(widget);
  GdkEvent* event = gdk_event_new(type);
  auto& values = *reinterpret_cast<Event*>(event);
  values.window = GDK_WINDOW(g_object_ref(surface));
  values.send_event = TRUE;
  values.time = static_cast<guint32>(g_get_monotonic_time() / 1000);
  values.x = x * gtk_widget_get_allocated_width(widget);
  values.y = y < 0 ? height + y : y * height;
  int left = 0, top = 0;
  gdk_window_get_origin(surface, &left, &top);
  values.x_root = left + values.x;
  values.y_root = top + values.y;
  fill(values);
  gdk_event_set_device(event, gdk_seat_get_pointer(gdk_display_get_default_seat(gdk_display_get_default())));
  gtk_main_do_event(event);
  gdk_event_free(event);
}

struct Scroll {
  double speed;
  double seconds;
  double startedAt;
  double moved = 0;
};

uint64_t readBytes(const char* line) { return strtoull(line, nullptr, 10) << 10; }

/** What the drivers of the kernel hold for this process. Each client may have several files. */
uint64_t graphicsBytes() {
  std::map<std::string, uint64_t> clients;
  DIR* folder = opendir("/proc/self/fdinfo");
  if (!folder) return 0;
  while (const dirent* entry = readdir(folder)) {
    FILE* file = fopen((std::string("/proc/self/fdinfo/") + entry->d_name).c_str(), "re");
    if (!file) continue;
    char line[256];
    std::string client;
    uint64_t bytes = 0;
    while (fgets(line, sizeof line, file)) {
      const char* value = strchr(line, ':');
      if (strncmp(line, "drm-client-id:", 14) == 0) client = value + 1;
      if (strncmp(line, "drm-resident-", 13) == 0 && value) bytes += readBytes(value + 1);
    }
    fclose(file);
    if (!client.empty()) clients[client] = bytes;
  }
  closedir(folder);
  uint64_t sum = 0;
  for (const auto& [client, bytes] : clients) sum += bytes;
  return sum;
}

using Swap = unsigned (*)(void*, void*);
Swap swapBuffers;

unsigned countedSwap(void* display, void* surface) {
  const unsigned result = swapBuffers(display, surface);
  trial::write("F %.5f\n", trial::now());
  return result;
}

}  // namespace

/** Only reached through LD_PRELOAD: whoever looks for the function that shows a frame gets ours. */
extern "C" __attribute__((visibility("default"))) void* dlsym(void* library, const char* name) noexcept {
  static const auto real = reinterpret_cast<void* (*)(void*, const char*)>(dlvsym(RTLD_NEXT, "dlsym", "GLIBC_2.2.5"));
  void* found = real(library, name);
  if (!found || strcmp(name, "eglSwapBuffers") != 0) return found;
  swapBuffers = reinterpret_cast<Swap>(found);
  return reinterpret_cast<void*>(countedSwap);
}

namespace trial {

double now() {
  timespec time;
  clock_gettime(CLOCK_MONOTONIC, &time);
  return static_cast<double>(time.tv_sec) + static_cast<double>(time.tv_nsec) / 1e9;
}

void prepare() {}

Sample sample() {
  Sample result;
  if (FILE* file = fopen("/proc/self/smaps_rollup", "re")) {
    char line[256];
    while (fgets(line, sizeof line, file)) {
      if (strncmp(line, "Private_Dirty:", 14) == 0) result.dirty = readBytes(line + 14);
      if (strncmp(line, "Private_Clean:", 14) == 0) result.footprint += readBytes(line + 14);
      if (strncmp(line, "Swap:", 5) == 0) result.swapped = readBytes(line + 5);
    }
    fclose(file);
  }
  // What would be free again without this process.
  result.footprint += result.dirty + result.swapped;
  result.graphics = graphicsBytes();
  const struct mallinfo2 heap = mallinfo2();
  result.heap = heap.uordblks + heap.hblkhd;
  rusage usage;
  getrusage(RUSAGE_SELF, &usage);
  timespec own;
  clock_gettime(CLOCK_THREAD_CPUTIME_ID, &own);
  result.cpuMicros = (usage.ru_utime.tv_sec + usage.ru_stime.tv_sec) * 1'000'000 + usage.ru_utime.tv_usec + usage.ru_stime.tv_usec -
                     (own.tv_sec * 1'000'000 + own.tv_nsec / 1000);
  return result;
}

void writeThreads() {
  DIR* folder = opendir("/proc/self/task");
  if (!folder) return;
  const int64_t microsPerTick = 1'000'000 / sysconf(_SC_CLK_TCK);
  while (const dirent* entry = readdir(folder)) {
    const unsigned long id = strtoul(entry->d_name, nullptr, 10);
    FILE* file = id ? fopen((std::string("/proc/self/task/") + entry->d_name + "/stat").c_str(), "re") : nullptr;
    if (!file) continue;
    char line[512] = "";
    if (fgets(line, sizeof line, file)) {
      // The name is in brackets and may hold some itself.
      char* name = strchr(line, '(');
      char* rest = strrchr(line, ')');
      unsigned long user = 0, system = 0;
      if (name && rest && sscanf(rest + 1, " %*c %*d %*d %*d %*d %*d %*u %*u %*u %*u %*u %lu %lu", &user, &system) == 2) {
        *rest = '\0';
        writeThread(id == static_cast<unsigned long>(getpid()) ? "main" : name + 1, id, static_cast<int64_t>(user + system) * microsPerTick);
      }
    }
    fclose(file);
  }
  closedir(folder);
}

}  // namespace trial

/** Two fingers that move at [speed] points a second for so long, over the middle of the window. */
TRIAL(void, scroll)(JNIEnv*, jclass, jdouble speed, jdouble seconds) {
  const auto step = [](void* data) -> gboolean {
    auto& scroll = *static_cast<Scroll*>(data);
    const double elapsed = trial::now() - scroll.startedAt;
    const bool isOver = elapsed >= scroll.seconds;
    const double lines = isOver ? 0 : (elapsed * scroll.speed - scroll.moved) / trial::kPointsPerLine;
    scroll.moved += lines * trial::kPointsPerLine;
    send<GdkEventScroll>(GDK_SCROLL, 0.5, 0.5, [&](GdkEventScroll& event) {
      event.direction = GDK_SCROLL_SMOOTH;
      event.delta_y = lines;
      event.is_stop = isOver;
    });
    return isOver ? G_SOURCE_REMOVE : G_SOURCE_CONTINUE;
  };
  g_timeout_add_full(G_PRIORITY_HIGH, 8, step, new Scroll{speed, seconds, trial::now()}, [](void* data) { delete static_cast<Scroll*>(data); });
}

/** The pointer goes to these fractions of the window, or so many points above its lower edge if [y] is negative. */
TRIAL(void, move)(JNIEnv*, jclass, jdouble x, jdouble y) {
  onMainThread([x, y] { send<GdkEventMotion>(GDK_MOTION_NOTIFY, x, y, [](GdkEventMotion&) {}); });
}

TRIAL(void, hide)(JNIEnv*, jclass, jboolean isHidden) {
  onMainThread([isHidden] {
    GtkWidget* widget = window();
    if (!widget) return;
    if (isHidden) {
      gtk_window_iconify(GTK_WINDOW(widget));
    } else {
      gtk_window_deiconify(GTK_WINDOW(widget));
    }
  });
}

TRIAL(void, resize)(JNIEnv*, jclass, jdouble width, jdouble height) {
  onMainThread([width, height] {
    if (GtkWidget* widget = window()) gtk_window_resize(GTK_WINDOW(widget), static_cast<int>(std::lround(width)), static_cast<int>(std::lround(height)));
  });
}
