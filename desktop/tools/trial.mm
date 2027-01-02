// What tools/measure.sh needs inside the app: numbers many times a second, the moment at which each
// frame got on the screen, and a wheel and a pointer without touching the real ones. Only loaded by a
// trial run, which inserts it and names it in PIXELPLAYER_TRIAL_LIBRARY. Writes lines that tools/report.py reads:
//
//     S time footprint graphics malloc dirty swapped cpu    20 times a second, bytes and microseconds
//     F time                                        a frame on the screen
//     M time name                                   a mark of Trial.kt
//     T thread microseconds                         threads at the last mark
#import <Cocoa/Cocoa.h>
#import <QuartzCore/QuartzCore.h>
#import <jni.h>
#import <mach/mach.h>
#import <malloc/malloc.h>
#import <objc/runtime.h>
#include <cstdio>
#include <mutex>
#include <pthread.h>
#include <sys/resource.h>
#include <thread>
#include <time.h>
#include <unistd.h>

#define TRIAL(type, name) extern "C" JNIEXPORT type JNICALL Java_com_pixel_player_desktop_TrialNative_##name

namespace {
FILE *out;
std::mutex lock;
IMP next_drawable;

void write(const char *format, auto... values) {
  std::lock_guard<std::mutex> guard(lock);
  fprintf(out, format, values...);
}

void sample() {
  task_vm_info_data_t info;
  mach_msg_type_number_t count = TASK_VM_INFO_COUNT;
  task_info(mach_task_self(), TASK_VM_INFO, reinterpret_cast<task_info_t>(&info), &count);
  malloc_statistics_t heap;
  malloc_zone_statistics(nullptr, &heap);
  rusage usage;
  getrusage(RUSAGE_SELF, &usage);
  // Without this thread, which the app doesn't have.
  const long own = clock_gettime_nsec_np(CLOCK_THREAD_CPUTIME_ID) / 1000;
  const long cpu = (usage.ru_utime.tv_sec + usage.ru_stime.tv_sec) * 1000000L + usage.ru_utime.tv_usec + usage.ru_stime.tv_usec - own;
  write("S %.4f %llu %lld %zu %llu %llu %ld\n", CACurrentMediaTime(), info.phys_footprint, info.ledger_tag_graphics_footprint,
        heap.size_in_use, info.internal, info.compressed, cpu);
}

void sample_threads() {
  thread_act_array_t threads;
  mach_msg_type_number_t count;
  task_threads(mach_task_self(), &threads, &count);
  for (mach_msg_type_number_t i = 0; i < count; i++) {
    thread_basic_info_data_t info;
    mach_msg_type_number_t size = THREAD_BASIC_INFO_COUNT;
    char name[64] = "";
    if (thread_info(threads[i], THREAD_BASIC_INFO, reinterpret_cast<thread_info_t>(&info), &size) == KERN_SUCCESS) {
      if (pthread_t thread = pthread_from_mach_thread_np(threads[i])) pthread_getname_np(thread, name, sizeof name);
      for (char *c = name; *c; c++) if (*c == ' ') *c = '_';
      const long micros = (info.user_time.seconds + info.system_time.seconds) * 1000000L + info.user_time.microseconds + info.system_time.microseconds;
      write("T %s:%u %ld\n", *name ? name : "other", threads[i], micros);
    }
    mach_port_deallocate(mach_task_self(), threads[i]);
  }
  vm_deallocate(mach_task_self(), reinterpret_cast<vm_address_t>(threads), count * sizeof(thread_act_t));
}

id next_drawable_watched(id self, SEL selector) {
  id<CAMetalDrawable> drawable = reinterpret_cast<id (*)(id, SEL)>(next_drawable)(self, selector);
  [drawable addPresentedHandler:^(id<MTLDrawable> shown) {
    if (shown.presentedTime > 0) write("F %.5f\n", shown.presentedTime);
  }];
  return drawable;
}

NSView *content() {
  for (NSWindow *window in NSApp.windows) {
    if (window.isVisible && [window.contentView.layer isKindOfClass:CAMetalLayer.class]) return window.contentView;
  }
  return nil;
}

BOOL set_policy(id, SEL, NSApplicationActivationPolicy) { return YES; }

/** Loaded before the app, so that it never gets the Dock icon that it asks for. */
__attribute__((constructor)) void stay_out_of_dock() {
  method_setImplementation(class_getInstanceMethod(NSApplication.class, @selector(setActivationPolicy:)), (IMP)set_policy);
}

/** The point at these fractions of the view, in the window. */
NSPoint point(NSView *view, double x, double y) {
  const NSSize size = view.bounds.size;
  if (y < 0) y = 1 + y / size.height;
  return [view convertPoint:NSMakePoint(x * size.width, view.isFlipped ? y * size.height : (1 - y) * size.height) toView:nil];
}
}  // namespace

TRIAL(void, start)(JNIEnv *env, jclass, jstring path) {
  const char *name = env->GetStringUTFChars(path, nullptr);
  out = fopen(name, "w");
  env->ReleaseStringUTFChars(path, name);
  next_drawable = method_setImplementation(class_getInstanceMethod(CAMetalLayer.class, @selector(nextDrawable)), (IMP)next_drawable_watched);
  std::thread([] {
    pthread_setname_np("trial");
    while (true) {
      sample();
      usleep(50000);
    }
  }).detach();
}

TRIAL(void, mark)(JNIEnv *env, jclass, jstring name) {
  // Somebody may go on working: nothing is drawn below other windows, and their pointer must not count.
  dispatch_async(dispatch_get_main_queue(), ^{
    NSWindow *window = content().window;
    window.level = NSFloatingWindowLevel;
    window.ignoresMouseEvents = YES;
  });
  const char *text = env->GetStringUTFChars(name, nullptr);
  write("M %.4f %s\n", CACurrentMediaTime(), text);
  env->ReleaseStringUTFChars(name, text);
  sample_threads();
  std::lock_guard<std::mutex> guard(lock);
  fflush(out);
}

/** Two fingers that move at [speed] points a second for so long, over the middle of the window. */
TRIAL(void, scroll)(JNIEnv *, jclass, jdouble speed, jdouble seconds) {
  dispatch_async(dispatch_get_main_queue(), ^{
    NSView *view = content();
    const NSPoint at = point(view, 0.5, 0.5);
    const CGFloat height = NSScreen.screens.firstObject.frame.size.height;
    dispatch_source_t timer = dispatch_source_create(DISPATCH_SOURCE_TYPE_TIMER, 0, DISPATCH_TIMER_STRICT, dispatch_get_main_queue());
    const double startedAt = CACurrentMediaTime();
    __block double moved = 0;
    __block bool is_first = true;
    void (^send)(int, int64_t) = ^(int points, int64_t phase) {
      CGEventRef event = CGEventCreateScrollWheelEvent(nullptr, kCGScrollEventUnitPixel, 2, -points, 0);
      CGEventSetIntegerValueField(event, kCGScrollWheelEventScrollPhase, phase);
      CGEventSetLocation(event, CGPointMake(at.x, height - at.y));
      [view scrollWheel:[NSEvent eventWithCGEvent:event]];
      CFRelease(event);
    };
    dispatch_source_set_event_handler(timer, ^{
      const double elapsed = CACurrentMediaTime() - startedAt;
      if (elapsed >= seconds) {
        dispatch_source_cancel(timer);
        send(0, 4);
        return;
      }
      const int points = (int)(elapsed * speed - moved);
      if (points == 0) return;
      moved += points;
      send(points, is_first ? 1 : 2);
      is_first = false;
    });
    dispatch_source_set_timer(timer, DISPATCH_TIME_NOW, NSEC_PER_SEC / 120, 0);
    dispatch_resume(timer);
  });
}

/** The pointer goes to these fractions of the window, or so many points above its lower edge if [y] is negative. */
TRIAL(void, move)(JNIEnv *, jclass, jdouble x, jdouble y) {
  dispatch_async(dispatch_get_main_queue(), ^{
    NSView *view = content();
    NSEvent *event = [NSEvent mouseEventWithType:NSEventTypeMouseMoved
                                        location:point(view, x, y)
                                   modifierFlags:0
                                       timestamp:NSProcessInfo.processInfo.systemUptime
                                    windowNumber:view.window.windowNumber
                                         context:nil
                                     eventNumber:0
                                      clickCount:0
                                        pressure:0];
    [view mouseMoved:event];
  });
}

TRIAL(void, hide)(JNIEnv *, jclass, jboolean hidden) {
  dispatch_async(dispatch_get_main_queue(), ^{
    if (hidden) {
      [NSApp hide:nil];
    } else {
      [NSApp unhide:nil];
    }
  });
}

/** The window grows or shrinks to this size the way it does when its title bar is double-clicked. */
TRIAL(void, resize)(JNIEnv *, jclass, jdouble width, jdouble height) {
  dispatch_async(dispatch_get_main_queue(), ^{
    NSWindow *window = content().window;
    NSRect frame = window.frame;
    frame.origin.y += frame.size.height - height;
    frame.size = NSMakeSize(width, height);
    [window setFrame:frame display:YES animate:YES];
  });
}
