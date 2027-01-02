#include "platform.h"

#include <dispatch/dispatch.h>
#include <pthread.h>
#include <time.h>

namespace pixelplayer {

int64_t nowNs() { return static_cast<int64_t>(clock_gettime_nsec_np(CLOCK_UPTIME_RAW)); }

void prepareThread(const char* name) {
  pthread_setname_np(name);
  pthread_set_qos_class_self_np(QOS_CLASS_USER_INITIATED, 0);
}

void runLater(int64_t ms, std::function<void()> action) {
  dispatch_after(dispatch_time(DISPATCH_TIME_NOW, ms * 1'000'000), dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{ action(); });
}

Semaphore::Semaphore() : semaphore_(dispatch_semaphore_create(0)) {}
Semaphore::~Semaphore() { dispatch_release(static_cast<dispatch_semaphore_t>(semaphore_)); }
void Semaphore::post() { dispatch_semaphore_signal(static_cast<dispatch_semaphore_t>(semaphore_)); }
void Semaphore::waitForPost(int64_t ms) {
  dispatch_semaphore_wait(static_cast<dispatch_semaphore_t>(semaphore_),
                          ms < 0 ? DISPATCH_TIME_FOREVER : dispatch_time(DISPATCH_TIME_NOW, ms * 1'000'000));
}

}  // namespace pixelplayer
