#pragma once

#include <dispatch/dispatch.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <memory>
#include <optional>

// What the threads of the engine share. The audio callback is always on one side, so nothing here
// locks or allocates once it is made.

namespace pixelplayer {

/** Fixed-size queue from one thread to one other. */
template <typename T, size_t kCapacity>
class SpscQueue {
  static_assert((kCapacity & (kCapacity - 1)) == 0);

 public:
  bool push(const T& item) {
    const size_t head = head_.load(std::memory_order_relaxed);
    if (head - tail_.load(std::memory_order_acquire) == kCapacity) return false;
    items_[head & (kCapacity - 1)] = item;
    head_.store(head + 1, std::memory_order_release);
    return true;
  }

  std::optional<T> pop() {
    const size_t tail = tail_.load(std::memory_order_relaxed);
    if (tail == head_.load(std::memory_order_acquire)) return std::nullopt;
    T item = items_[tail & (kCapacity - 1)];
    tail_.store(tail + 1, std::memory_order_release);
    return item;
  }

  /** From the pushing side: whether the other one took everything. */
  bool isEmpty() const {
    return head_.load(std::memory_order_relaxed) == tail_.load(std::memory_order_acquire);
  }

 private:
  std::array<T, kCapacity> items_ = {};
  alignas(64) std::atomic<size_t> head_{0};
  alignas(64) std::atomic<size_t> tail_{0};
};

/** The latest value from one thread to one other; values that were not read in time are skipped. */
template <typename T>
class Mailbox {
 public:
  void put(const T& value) {
    slots_[back_] = value;
    back_ = shared_.exchange(back_ | kNew, std::memory_order_acq_rel) & kIndex;
  }

  /** Null when there is nothing new. Valid until the next call. */
  const T* take() {
    if (!(shared_.load(std::memory_order_relaxed) & kNew)) return nullptr;
    front_ = shared_.exchange(front_, std::memory_order_acq_rel) & kIndex;
    return &slots_[front_];
  }

 private:
  static constexpr int kIndex = 3;
  static constexpr int kNew = 4;

  std::array<T, 3> slots_ = {};
  std::atomic<int> shared_{1};
  int back_ = 0;
  int front_ = 2;
};

/** Stereo samples from one thread to one other. */
class FrameRing {
 public:
  /** [frames] is rounded up to a power of two. */
  explicit FrameRing(size_t frames) {
    while (capacity_ < frames) capacity_ *= 2;
    samples_.reset(new float[capacity_ * 2]);
  }

  size_t capacity() const { return capacity_; }
  /** Frames that were written in all. */
  int64_t written() const { return head_.load(std::memory_order_acquire); }
  int64_t consumed() const { return tail_.load(std::memory_order_acquire); }
  size_t readable() const { return static_cast<size_t>(written() - tail_.load(std::memory_order_acquire)); }

  /** Returns how many frames fitted. */
  size_t write(const float* samples, size_t frames) {
    const int64_t head = head_.load(std::memory_order_relaxed);
    const size_t used = static_cast<size_t>(head - tail_.load(std::memory_order_acquire));
    frames = std::min(frames, capacity_ - used);
    const size_t start = static_cast<size_t>(head) & (capacity_ - 1);
    const size_t first = std::min(frames, capacity_ - start);
    memcpy(&samples_[start * 2], samples, first * 2 * sizeof(float));
    memcpy(&samples_[0], samples + first * 2, (frames - first) * 2 * sizeof(float));
    head_.store(head + static_cast<int64_t>(frames), std::memory_order_release);
    return frames;
  }

  /** The next frames that lie together, at most [frames]; sets [frames] to how many there are. */
  const float* peek(size_t& frames) const {
    const int64_t tail = tail_.load(std::memory_order_relaxed);
    const size_t start = static_cast<size_t>(tail) & (capacity_ - 1);
    const size_t ready = static_cast<size_t>(head_.load(std::memory_order_acquire) - tail);
    frames = std::min({frames, ready, capacity_ - start});
    return &samples_[start * 2];
  }

  void consume(size_t frames) {
    tail_.store(tail_.load(std::memory_order_relaxed) + static_cast<int64_t>(frames), std::memory_order_release);
  }

 private:
  size_t capacity_ = 1;
  std::unique_ptr<float[]> samples_;
  alignas(64) std::atomic<int64_t> head_{0};
  alignas(64) std::atomic<int64_t> tail_{0};
};

/** Wakes the worker. Signalling neither locks nor allocates, so the audio callback may do it. */
class Semaphore {
 public:
  Semaphore() : semaphore_(dispatch_semaphore_create(0)) {}
  ~Semaphore() { dispatch_release(semaphore_); }
  Semaphore(const Semaphore&) = delete;
  Semaphore& operator=(const Semaphore&) = delete;

  void signal() {
    // One pending wake-up is enough for any number of reasons.
    if (!isSignalled_.exchange(true, std::memory_order_acq_rel)) dispatch_semaphore_signal(semaphore_);
  }

  /** Waits for a signal, at most [ms] unless it is negative. */
  void wait(int64_t ms) {
    dispatch_semaphore_wait(semaphore_, ms < 0 ? DISPATCH_TIME_FOREVER : dispatch_time(DISPATCH_TIME_NOW, ms * 1'000'000));
    isSignalled_.exchange(false, std::memory_order_acq_rel);
  }

 private:
  dispatch_semaphore_t semaphore_;
  std::atomic<bool> isSignalled_{false};
};

}  // namespace pixelplayer
