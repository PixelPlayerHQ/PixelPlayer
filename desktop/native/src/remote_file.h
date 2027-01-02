#pragma once

#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <map>
#include <memory>
#include <mutex>
#include <optional>
#include <set>
#include <string>

#include "http.h"
#include "platform.h"

namespace pixelplayer {

/**
 * A song on a server that is copied to a local file while it plays. A reader that asks for a part
 * which is not there yet waits for it, and the copy goes on from that part. Lost connections are
 * taken up again where they broke off.
 *
 * It loads while a reader has it open or after load(). Everything may be called from any thread.
 */
class RemoteFile : public std::enable_shared_from_this<RemoteFile> {
 public:
  /** The numbers are known to SongStream.kt. */
  enum Status { kLoading = 0, kComplete = 1, kFailed = 2 };
  enum Failure { kNoFailure = 0, kNetwork = 1, kRefused = 2, kDisk = 3 };

  struct State {
    Status status = kLoading;
    int64_t loaded = 0;
    /** -1 as long as the server did not say. */
    int64_t size = -1;
    Failure failure = kNoFailure;
    HttpError error = HttpError::kNone;
    /** Of a server that [kRefused], with the start of what it said. */
    int httpStatus = 0;
    std::string answer;
  };

  /** As in SongStream.kt. */
  struct Limits {
    int64_t maxUnknownBytes = int64_t{2} << 30;
    int64_t reservedBytes = int64_t{256} << 20;
    int64_t patienceNs = 60'000'000'000;
  };

  /** Writes to [path], which it makes anew. [durationMs] is for songs that do not tell, 0 if unknown. */
  RemoteFile(std::string path, int64_t durationMs, Limits limits);
  RemoteFile(std::string path, HttpRequest request, int64_t durationMs) : RemoteFile(std::move(path), durationMs, Limits{}) {
    request_ = std::move(request);
  }
  ~RemoteFile();
  RemoteFile(const RemoteFile&) = delete;
  RemoteFile& operator=(const RemoteFile&) = delete;

  const std::string& path() const { return path_; }
  int64_t durationMs() const { return durationMs_; }

  /** How to ask for the song. Until then, everybody waits. */
  void provide(HttpRequest request);

  /** Loads all of it, also without a reader. Tries again after a failure. */
  void load();
  /** Takes back load(). */
  void unload();
  /** While suspended, nothing is asked of the server. A reader fails where the song is not there yet. */
  void suspend(bool isSuspended);

  State state() const;
  /** Waits until the state differs from a [loaded] count by [step] bytes or is final, at most [ms]. */
  State wait(int64_t loaded, int64_t step, int64_t ms);

 private:
  friend class RemoteReader;

  // With the lock.
  void schedule();
  void start(int64_t from, bool isJump);
  void cancelTransfer();
  void retry(HttpError error);
  void fail(Failure failure, HttpError error);
  bool isServed(int64_t position) const;
  bool hasRoomFor(int64_t bytes) const;
  int64_t available(int64_t position) const;
  int64_t firstHole(int64_t from) const;
  void add(int64_t from, int64_t to);

  // From the network.
  bool onResponse(uint64_t id, const HttpResponse& response);
  void onData(uint64_t id, const char* data, size_t size);
  void onEnd(uint64_t id, HttpError error);

  const std::string path_;
  const int64_t durationMs_;
  const Limits limits_;
  LocalFile file_;

  mutable std::mutex mutex_;
  std::condition_variable changed_;
  State state_;
  /** What is there: the start of each part and its end. Parts never touch. */
  std::map<int64_t, int64_t> parts_;
  std::optional<HttpRequest> request_;
  bool isWanted_ = false;
  bool isSuspended_ = false;
  int readers_ = 0;
  std::multiset<int64_t> waiting_;
  /** False when the server only sends the whole song from its start. */
  bool isRanged_ = true;

  std::shared_ptr<HttpTransfer> transfer_;
  uint64_t transferId_ = 0;
  int64_t position_ = 0;  // where the next byte of the transfer goes
  int64_t end_ = -1;      // where it ends, -1 for the end of the song
  /** Set while the transfer brings an error message instead of music. */
  bool isRefusal_ = false;
  int attempts_ = 0;
  bool isRetrying_ = false;
  int64_t progressAtNs_ = 0;
  /** So much more may be written before the free space is looked at again. */
  int64_t room_ = 0;
};

/** Reads a [RemoteFile] from one thread. */
class RemoteReader {
 public:
  static constexpr int kInterrupted = -1;
  static constexpr int kFailed = -2;

  explicit RemoteReader(std::shared_ptr<RemoteFile> file);
  ~RemoteReader();
  RemoteReader(const RemoteReader&) = delete;
  RemoteReader& operator=(const RemoteReader&) = delete;

  const RemoteFile& file() const { return *file_; }

  /** Waits for at least one byte. 0 at the end, or one of the values above. */
  int read(uint8_t* buffer, int size);
  /** Waits until the server told it. -1 if it does not. */
  int64_t size();
  int64_t position() const { return position_; }
  void seek(int64_t position) { position_ = position; }

  /** From any thread: ends a wait, and all later ones until resume(). */
  void interrupt();
  void resume() { isInterrupted_.store(false, std::memory_order_release); }
  bool isInterrupted() const { return isInterrupted_.load(std::memory_order_acquire); }

 private:
  const std::shared_ptr<RemoteFile> file_;
  int64_t position_ = 0;
  std::atomic<bool> isInterrupted_{false};
};

}  // namespace pixelplayer
