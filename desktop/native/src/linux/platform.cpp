#include "platform.h"

#include <semaphore.h>
#include <sys/prctl.h>
#include <time.h>

#include <cerrno>
#include <chrono>
#include <thread>
#include <utility>

namespace pixelplayer {

namespace {

timespec after(int64_t ms) {
  timespec time;
  clock_gettime(CLOCK_MONOTONIC, &time);
  time.tv_sec += ms / 1000;
  time.tv_nsec += ms % 1000 * 1'000'000;
  if (time.tv_nsec >= 1'000'000'000) {
    time.tv_sec++;
    time.tv_nsec -= 1'000'000'000;
  }
  return time;
}

}  // namespace

int64_t nowNs() {
  timespec time;
  clock_gettime(CLOCK_MONOTONIC, &time);
  return int64_t{time.tv_sec} * 1'000'000'000 + time.tv_nsec;
}

/** Linux keeps the first 15 characters. */
void prepareThread(const char* name) { prctl(PR_SET_NAME, name); }

void runLater(int64_t ms, std::function<void()> action) {
  std::thread([ms, action = std::move(action)] {
    std::this_thread::sleep_for(std::chrono::milliseconds(ms));
    action();
  }).detach();
}

Semaphore::Semaphore() : semaphore_(new sem_t) { sem_init(static_cast<sem_t*>(semaphore_), 0, 0); }
Semaphore::~Semaphore() {
  sem_destroy(static_cast<sem_t*>(semaphore_));
  delete static_cast<sem_t*>(semaphore_);
}
void Semaphore::post() { sem_post(static_cast<sem_t*>(semaphore_)); }
void Semaphore::waitForPost(int64_t ms) {
  auto* semaphore = static_cast<sem_t*>(semaphore_);
  const timespec end = after(ms < 0 ? 0 : ms);
  while ((ms < 0 ? sem_wait(semaphore) : sem_clockwait(semaphore, CLOCK_MONOTONIC, &end)) != 0 && errno == EINTR) {
  }
}

}  // namespace pixelplayer
