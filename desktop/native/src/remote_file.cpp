#include "remote_file.h"

#include <dispatch/dispatch.h>
#include <fcntl.h>
#include <sys/statvfs.h>
#include <time.h>
#include <unistd.h>

#include <algorithm>
#include <cerrno>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <optional>

namespace pixelplayer {

namespace {

/** A part so close behind what is being loaded is waited for. */
constexpr int64_t kReach = 128 << 10;
/**
 * What a jump asks for first. Finding a place in a song takes several jumps, and a request that
 * ends by itself leaves its connection to the next one.
 */
constexpr int64_t kJumpBytes = 256 << 10;
constexpr int64_t kFirstPatienceNs = 20'000'000'000;
/** A server that can't be reached at the start of a song is asked so many times more. */
constexpr int kFirstAttempts = 2;
constexpr int64_t kFirstDelayMs = 250;
constexpr int64_t kLongestDelayMs = 4'000;
constexpr size_t kMaxAnswer = 4096;
/** Others fill the disk too, so its free space is looked at again after so much. */
constexpr int64_t kRoomStep = 16 << 20;

int64_t nowNs() { return static_cast<int64_t>(clock_gettime_nsec_np(CLOCK_UPTIME_RAW)); }

/** What servers send instead of a song when something is wrong, with any status. */
bool isMessage(const std::string& contentType) {
  return contentType.find("json") != std::string::npos || contentType.find("xml") != std::string::npos ||
         contentType.find("text/") == 0;
}

/** The places that a 206 is about: bytes 0-99/1000. */
struct Range {
  int64_t from = 0;
  int64_t to = 0;  // the last one
  int64_t total = -1;  // -1 if the server does not know it
};

std::optional<Range> rangeOf(const HttpResponse& response) {
  const std::string text = response.header("content-range");
  Range range;
  char total[24] = {};
  if (sscanf(text.c_str(), "bytes %lld-%lld/%23[0-9*]", &range.from, &range.to, total) != 3) return std::nullopt;
  if (total[0] != '*') range.total = strtoll(total, nullptr, 10);
  const bool isInside = range.from >= 0 && range.to >= range.from && (range.total < 0 || range.to < range.total);
  const bool isWhole = response.length < 0 || response.length == range.to - range.from + 1;
  return isInside && isWhole ? std::optional(range) : std::nullopt;
}

}  // namespace

RemoteFile::RemoteFile(std::string path, int64_t durationMs, Limits limits)
    : path_(std::move(path)), durationMs_(durationMs), limits_(limits) {
  file_ = ::open(path_.c_str(), O_RDWR | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
  if (file_ < 0) {
    state_.status = kFailed;
    state_.failure = kDisk;
  }
}

RemoteFile::~RemoteFile() {
  if (transfer_) transfer_->cancel();
  if (file_ >= 0) ::close(file_);
}

void RemoteFile::provide(HttpRequest request) {
  const std::lock_guard<std::mutex> lock(mutex_);
  request_ = std::move(request);
  schedule();
}

void RemoteFile::load() {
  const std::lock_guard<std::mutex> lock(mutex_);
  isWanted_ = true;
  if (state_.status == kFailed && file_ >= 0) {
    state_.status = kLoading;
    state_.failure = kNoFailure;
    state_.error = HttpError::kNone;
    state_.httpStatus = 0;
    state_.answer.clear();
    attempts_ = 0;
    progressAtNs_ = 0;
  }
  schedule();
}

void RemoteFile::unload() {
  const std::lock_guard<std::mutex> lock(mutex_);
  isWanted_ = false;
  schedule();
}

void RemoteFile::suspend(bool isSuspended) {
  const std::lock_guard<std::mutex> lock(mutex_);
  isSuspended_ = isSuspended;
  schedule();
}

RemoteFile::State RemoteFile::state() const {
  const std::lock_guard<std::mutex> lock(mutex_);
  return state_;
}

RemoteFile::State RemoteFile::wait(int64_t loaded, int64_t step, int64_t ms) {
  std::unique_lock<std::mutex> lock(mutex_);
  changed_.wait_for(lock, std::chrono::milliseconds(ms),
                    [&] { return state_.status != kLoading || state_.loaded >= loaded + step; });
  return state_;
}

// With the lock.

/** Sees to it that what is needed most is being loaded. */
void RemoteFile::schedule() {
  if (state_.status != kLoading) return;
  if (isSuspended_ || (!isWanted_ && readers_ == 0)) {
    cancelTransfer();
    // The time until then does not count as one without an answer.
    progressAtNs_ = 0;
    // A reader that has just opened the song waits for its size.
    const bool isNeeded = !waiting_.empty() || (readers_ > 0 && state_.loaded == 0);
    if (isSuspended_ && isNeeded) fail(kNetwork, HttpError::kOffline);
    return;
  }
  if (isRetrying_ || !request_) return;
  const bool isWaitedFor = !waiting_.empty();
  if (transfer_) {
    if (!isWaitedFor || !isRanged_ || std::any_of(waiting_.begin(), waiting_.end(), [this](int64_t p) { return isServed(p); })) return;
  }
  // Waiting readers come first, then what follows the last part, then the gaps that jumps have left.
  if (isWaitedFor && isRanged_) {
    start(*waiting_.begin(), *waiting_.begin() != position_);
  } else {
    start(isRanged_ ? firstHole(position_) : 0, false);
  }
}

bool RemoteFile::isServed(int64_t position) const {
  return transfer_ && position >= position_ && position - position_ <= kReach && (end_ < 0 || position < end_);
}

bool RemoteFile::hasRoomFor(int64_t bytes) const {
  struct statvfs disk;
  if (fstatvfs(file_, &disk) != 0) return true;
  const auto free = static_cast<int64_t>(disk.f_bavail) * static_cast<int64_t>(disk.f_frsize);
  return free > limits_.reservedBytes && free - limits_.reservedBytes >= bytes;
}

void RemoteFile::start(int64_t from, bool isJump) {
  cancelTransfer();
  const auto next = parts_.upper_bound(from);
  end_ = next != parts_.end() ? next->first : state_.size;
  if (isJump && (end_ < 0 || end_ > from + kJumpBytes)) end_ = from + kJumpBytes;
  position_ = from;
  isRefusal_ = false;
  if (progressAtNs_ == 0) progressAtNs_ = nowNs();

  HttpRequest request = *request_;
  // A compressed answer has no places to jump to.
  request.headers.emplace_back("Accept-Encoding", "identity");
  request.headers.emplace_back("Range", "bytes=" + std::to_string(from) + "-" + (end_ >= 0 ? std::to_string(end_ - 1) : ""));
  const uint64_t id = ++transferId_;
  const std::weak_ptr<RemoteFile> file = weak_from_this();
  HttpHandler handler;
  handler.onResponse = [file, id](const HttpResponse& response) {
    const auto self = file.lock();
    return self && self->onResponse(id, response);
  };
  handler.onData = [file, id](const char* data, size_t size) {
    if (const auto self = file.lock()) self->onData(id, data, size);
  };
  handler.onEnd = [file, id](HttpError error) {
    if (const auto self = file.lock()) self->onEnd(id, error);
  };
  transfer_ = startHttp(request, std::move(handler));
}

void RemoteFile::cancelTransfer() {
  if (!transfer_) return;
  transfer_->cancel();
  transfer_.reset();
  transferId_++;
}

void RemoteFile::fail(Failure failure, HttpError error) {
  cancelTransfer();
  state_.status = kFailed;
  state_.failure = failure;
  state_.error = error;
  changed_.notify_all();
}

/** Tries again after a while that gets longer each time, unless nothing came for too long. */
void RemoteFile::retry(HttpError error) {
  const bool hasBegun = state_.loaded > 0;
  const bool isHopeless = error == HttpError::kUntrusted || error == HttpError::kInvalidUrl ||
                          (!hasBegun && attempts_ >= kFirstAttempts && error != HttpError::kLost && error != HttpError::kTimeout);
  if (isHopeless || nowNs() - progressAtNs_ > (hasBegun ? limits_.patienceNs : std::min(limits_.patienceNs, kFirstPatienceNs))) {
    fail(kNetwork, error);
    return;
  }
  const int64_t delayMs = std::min(kLongestDelayMs, kFirstDelayMs << std::min(attempts_, 10));
  attempts_++;
  isRetrying_ = true;
  const std::weak_ptr<RemoteFile> file = weak_from_this();
  dispatch_after(dispatch_time(DISPATCH_TIME_NOW, delayMs * 1'000'000), dispatch_get_global_queue(QOS_CLASS_USER_INITIATED, 0), ^{
    const auto self = file.lock();
    if (!self) return;
    const std::lock_guard<std::mutex> lock(self->mutex_);
    self->isRetrying_ = false;
    self->schedule();
  });
}

int64_t RemoteFile::available(int64_t position) const {
  auto part = parts_.upper_bound(position);
  if (part == parts_.begin()) return 0;
  --part;
  return std::max<int64_t>(0, part->second - position);
}

/** The first place at or after [from] that is missing, else the first one of all. */
int64_t RemoteFile::firstHole(int64_t from) const {
  const int64_t hole = from + available(from);
  if (hole == 0 || state_.size < 0 || hole < state_.size) return hole;
  return available(0);
}

void RemoteFile::add(int64_t from, int64_t to) {
  auto next = parts_.upper_bound(from);
  if (next != parts_.begin()) {
    const auto before = std::prev(next);
    if (before->second >= from) {
      from = before->first;
      to = std::max(to, before->second);
      parts_.erase(before);
    }
  }
  while (next != parts_.end() && next->first <= to) {
    to = std::max(to, next->second);
    next = parts_.erase(next);
  }
  parts_[from] = to;
  state_.loaded = 0;
  for (const auto& [start, end] : parts_) state_.loaded += end - start;
}

// From the network.

bool RemoteFile::onResponse(uint64_t id, const HttpResponse& response) {
  const std::lock_guard<std::mutex> lock(mutex_);
  if (id != transferId_) return false;
  const int status = response.status;
  if (status == 408 || status == 429 || status >= 500) {
    // The end of the transfer, which follows, leads to another try.
    isRefusal_ = false;
    end_ = -2;
    state_.httpStatus = status;
    return false;
  }
  if (status == 416 && state_.size < 0 && position_ > 0 && available(0) == position_) {
    // There is nothing behind the last part, whose server did not know that.
    state_.size = position_;
    return false;
  }
  if ((status != 200 && status != 206) || isMessage(response.header("content-type"))) {
    isRefusal_ = true;
    state_.httpStatus = status;
    state_.answer.clear();
    return true;
  }
  state_.httpStatus = 0;
  int64_t size = -1;
  if (status == 206) {
    const std::optional<Range> range = rangeOf(response);
    if (!range || range->from != position_) {
      fail(kRefused, HttpError::kOther);
      return false;
    }
    size = range->total;
    // It may be less than what was asked for. The rest is the next request.
    end_ = end_ < 0 ? range->to + 1 : std::min(end_, range->to + 1);
  } else {
    isRanged_ = position_ == 0 && response.header("accept-ranges") == "bytes";
    position_ = 0;
    end_ = -1;
    size = response.length;
  }
  if (size >= 0 && state_.size >= 0 && size != state_.size) {
    // Another file than the one that the first parts are from.
    fail(kRefused, HttpError::kOther);
    return false;
  }
  if (size >= 0) state_.size = size;
  if (end_ < 0 || (state_.size >= 0 && end_ > state_.size)) end_ = state_.size;
  room_ = 0;
  if (state_.size >= 0 && !hasRoomFor(state_.size - state_.loaded)) {
    fail(kDisk, HttpError::kNone);
    return false;
  }
  changed_.notify_all();
  return true;
}

void RemoteFile::onData(uint64_t id, const char* data, size_t size) {
  const std::lock_guard<std::mutex> lock(mutex_);
  if (id != transferId_ || state_.status != kLoading) return;
  if (isRefusal_) {
    state_.answer.append(data, std::min(size, kMaxAnswer - std::min(kMaxAnswer, state_.answer.size())));
    return;
  }
  if (end_ >= 0) size = static_cast<size_t>(std::clamp<int64_t>(end_ - position_, 0, static_cast<int64_t>(size)));
  const auto bytes = static_cast<int64_t>(size);
  const bool isTooMuch = state_.size < 0 && position_ + bytes > limits_.maxUnknownBytes;
  if (isTooMuch || (room_ < bytes && !hasRoomFor(room_ = std::max(bytes, kRoomStep)))) {
    fail(kDisk, HttpError::kNone);
    return;
  }
  room_ -= bytes;
  for (size_t done = 0; done < size;) {
    const ssize_t written = pwrite(file_, data + done, size - done, position_ + static_cast<int64_t>(done));
    if (written < 0) {
      if (errno == EINTR) continue;
      fail(kDisk, HttpError::kNone);
      return;
    }
    done += static_cast<size_t>(written);
  }
  if (size == 0) return;
  const int64_t before = state_.loaded;
  add(position_, position_ + bytes);
  position_ += bytes;
  // A server without ranges starts over each time, which alone gets a song nowhere.
  if (state_.loaded > before) {
    attempts_ = 0;
    progressAtNs_ = nowNs();
  }
  changed_.notify_all();
}

void RemoteFile::onEnd(uint64_t id, HttpError error) {
  const std::lock_guard<std::mutex> lock(mutex_);
  if (id != transferId_) return;
  transfer_.reset();
  if (state_.status != kLoading) return;
  if (isRefusal_) {
    fail(kRefused, HttpError::kNone);
    return;
  }
  if (error == HttpError::kNone && end_ == -1) state_.size = end_ = position_;
  if (state_.size >= 0 && available(0) >= state_.size) {
    state_.status = kComplete;
    changed_.notify_all();
    return;
  }
  const bool isWhole = end_ >= 0 && position_ >= end_;
  if (isWhole) {
    schedule();
  } else {
    retry(error == HttpError::kNone || error == HttpError::kCancelled ? HttpError::kLost : error);
  }
}

// Reading.

RemoteReader::RemoteReader(std::shared_ptr<RemoteFile> file) : file_(std::move(file)) {
  const std::lock_guard<std::mutex> lock(file_->mutex_);
  file_->readers_++;
  file_->schedule();
}

RemoteReader::~RemoteReader() {
  const std::lock_guard<std::mutex> lock(file_->mutex_);
  file_->readers_--;
  file_->schedule();
}

int RemoteReader::read(uint8_t* buffer, int size) {
  {
    RemoteFile& file = *file_;
    std::unique_lock<std::mutex> lock(file.mutex_);
    int64_t ready = file.available(position_);
    if (ready == 0 && file.state_.size >= 0 && position_ >= file.state_.size) return 0;
    if (ready == 0) {
      const auto place = file.waiting_.insert(position_);
      file.schedule();
      file.changed_.wait(lock, [&] {
        ready = file.available(position_);
        return ready > 0 || isInterrupted() || file.state_.status != RemoteFile::kLoading ||
               (file.state_.size >= 0 && position_ >= file.state_.size);
      });
      file.waiting_.erase(place);
      // Another reader may wait for a part that only now gets its turn.
      if (!file.waiting_.empty()) file.schedule();
    }
    if (ready == 0) {
      if (isInterrupted()) return kInterrupted;
      return file.state_.status == RemoteFile::kFailed ? kFailed : 0;
    }
    size = static_cast<int>(std::min<int64_t>(size, ready));
  }
  const ssize_t count = pread(file_->file_, buffer, static_cast<size_t>(size), position_);
  if (count < 0) return kFailed;
  position_ += count;
  return static_cast<int>(count);
}

int64_t RemoteReader::size() {
  RemoteFile& file = *file_;
  std::unique_lock<std::mutex> lock(file.mutex_);
  file.changed_.wait(lock, [&] {
    return file.state_.size >= 0 || file.state_.loaded > 0 || isInterrupted() || file.state_.status != RemoteFile::kLoading;
  });
  return file.state_.size;
}

void RemoteReader::interrupt() {
  const std::lock_guard<std::mutex> lock(file_->mutex_);
  isInterrupted_.store(true, std::memory_order_release);
  file_->changed_.notify_all();
}

}  // namespace pixelplayer
