#pragma once

#include <atomic>
#include <cstdint>
#include <functional>
#include <string>

// What each system does in its own way, in src/<system>/platform.cpp and src/posix.

namespace pixelplayer {

/** Since some time in the past. Stands still while the computer sleeps. */
int64_t nowNs();

/** For the calling thread, which somebody waits for. */
void prepareThread(const char* name);

/** Runs [action] after so long, on any thread. */
void runLater(int64_t ms, std::function<void()> action);

/** Wakes the worker. Signalling neither locks nor allocates, so the audio callback may do it. */
class Semaphore {
 public:
  Semaphore();
  ~Semaphore();
  Semaphore(const Semaphore&) = delete;
  Semaphore& operator=(const Semaphore&) = delete;

  void signal() {
    // One pending wake-up is enough for any number of reasons.
    if (!isSignalled_.exchange(true, std::memory_order_acq_rel)) post();
  }

  /** Waits for a signal, at most [ms] unless it is negative. */
  void wait(int64_t ms) {
    waitForPost(ms);
    isSignalled_.exchange(false, std::memory_order_acq_rel);
  }

 private:
  void post();
  void waitForPost(int64_t ms);

  /** What the system has for it. */
  void* const semaphore_;
  std::atomic<bool> isSignalled_{false};
};

/** A file that threads read and write at any place. Others may rename and delete it meanwhile. */
class LocalFile {
 public:
  LocalFile() = default;
  ~LocalFile();
  LocalFile(const LocalFile&) = delete;
  LocalFile& operator=(const LocalFile&) = delete;

  /** An error number of errno.h, or 0. */
  int open(const std::string& path);
  /** An empty one for this user alone, also where there was one. */
  int create(const std::string& path);
  bool isOpen() const { return handle_ != kNone; }

  /** How many bytes there were, at most [size]. Negative if it can't be read. */
  int64_t read(void* buffer, size_t size, int64_t position) const;
  bool write(const char* data, size_t size, int64_t position);
  /** Negative if nobody knows. */
  int64_t size() const;
  /** What the disk still takes from this user. Negative if nobody knows. */
  int64_t freeBytes() const;

 private:
  static constexpr intptr_t kNone = -1;
  intptr_t handle_ = kNone;
};

}  // namespace pixelplayer
