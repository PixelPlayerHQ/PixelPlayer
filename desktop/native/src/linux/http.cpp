#include <arpa/inet.h>
#include <curl/curl.h>
#include <ifaddrs.h>
#include <net/if.h>
#include <signal.h>
#include <strings.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <mutex>
#include <optional>
#include <string>
#include <thread>
#include <unordered_map>
#include <utility>
#include <vector>

#include "http.h"
#include "http_redirect.h"
#include "library.h"
#include "platform.h"
#include "portal.h"

// libcurl of the system, with its certificates. One thread does all transfers and sleeps without them.

namespace pixelplayer {

namespace {

/** Of a redirect nobody reads the text. More of it than this is not waited for. */
constexpr size_t kRedirectText = 64 << 10;
/** So long a proxy stays the right one for a server. */
constexpr int64_t kProxyNs = 60'000'000'000;

#define CURL_FUNCTIONS(F)                                                                                                         \
  F(global_init) F(easy_init) F(easy_cleanup) F(easy_reset) F(easy_setopt) F(easy_getinfo) F(slist_append) F(slist_free_all)      \
  F(multi_init) F(multi_add_handle) F(multi_remove_handle) F(multi_perform) F(multi_info_read) F(multi_poll)      \
  F(multi_wakeup)

struct Curl : Library {
#define F(name) decltype(&curl_##name) name;
  CURL_FUNCTIONS(F)
#undef F

  /** Debian has the second one for programs that can't use OpenSSL, and some systems have only that. */
  Curl() : Library({"libcurl.so.4", "libcurl-gnutls.so.4"}) {
#define F(name) find(name, "curl_" #name);
    CURL_FUNCTIONS(F)
#undef F
    if (isComplete()) global_init(CURL_GLOBAL_DEFAULT);
  }
};

const Curl& curl() {
  static const Curl library;
  return library;
}

/** No network but the one inside this computer. */
bool isOffline() {
  ifaddrs* all = nullptr;
  if (getifaddrs(&all) != 0) return false;
  bool isOffline = true;
  for (const ifaddrs* one = all; one; one = one->ifa_next) {
    const bool isUsed = one->ifa_flags & IFF_UP && one->ifa_flags & IFF_RUNNING && !(one->ifa_flags & IFF_LOOPBACK);
    if (isUsed && one->ifa_addr && (one->ifa_addr->sa_family == AF_INET || one->ifa_addr->sa_family == AF_INET6)) isOffline = false;
  }
  freeifaddrs(all);
  return isOffline;
}

HttpError errorOf(CURLcode code) {
  switch (code) {
    case CURLE_OK: return HttpError::kNone;
    case CURLE_COULDNT_RESOLVE_HOST: return isOffline() ? HttpError::kOffline : HttpError::kNoHost;
    case CURLE_COULDNT_RESOLVE_PROXY:
    case CURLE_COULDNT_CONNECT: return isOffline() ? HttpError::kOffline : HttpError::kNoConnection;
    case CURLE_OPERATION_TIMEDOUT: return HttpError::kTimeout;
    case CURLE_SEND_ERROR:
    case CURLE_RECV_ERROR:
    case CURLE_GOT_NOTHING:
    case CURLE_PARTIAL_FILE:
    case CURLE_HTTP2:
    case CURLE_HTTP2_STREAM: return HttpError::kLost;
    case CURLE_SSL_CONNECT_ERROR:
    case CURLE_SSL_CERTPROBLEM:
    case CURLE_SSL_CIPHER:
    case CURLE_SSL_ISSUER_ERROR:
    case CURLE_SSL_INVALIDCERTSTATUS:
    case CURLE_PEER_FAILED_VERIFICATION: return HttpError::kUntrusted;
    case CURLE_URL_MALFORMAT:
    case CURLE_UNSUPPORTED_PROTOCOL: return HttpError::kInvalidUrl;
    default: return HttpError::kOther;
  }
}

/** All but the flag is used by the thread of [CurlThread] alone. */
class CurlTransfer final : public HttpTransfer {
 public:
  CurlTransfer(const HttpRequest& request, HttpHandler handler) : original(request), current(request), handler(std::move(handler)) {}
  ~CurlTransfer() override {
    curl().slist_free_all(headers);
    if (easy) curl().easy_cleanup(easy);
  }

  void cancel() override {
    isCancelled.store(true, std::memory_order_release);
    wake();
  }
  static void wake();

  std::atomic<bool> isCancelled{false};

  const HttpRequest original;
  HttpRequest current;
  const HttpHandler handler;
  CURL* easy = nullptr;
  curl_slist* headers = nullptr;
  HttpResponse response;
  /** What the last answer leads to, if it is not the last one. */
  std::optional<HttpRequest> next;
  int steps = 0;
  int64_t activeAtNs = 0;
  size_t skipped = 0;
  bool isStarted = false;
  /** Its name was looked up. Until then libcurl can't let go of it without waiting. */
  bool hasAddress = false;
  /** The handler knows the answer, or will never. */
  bool isAnswered = false;
  bool isRefused = false;
  /** The handler has heard of the end. */
  bool isEnded = false;

  int64_t deadlineNs() const { return activeAtNs + original.timeoutSeconds * int64_t{1'000'000'000}; }

  void end(HttpError error) {
    if (std::exchange(isEnded, true)) return;
    handler.onEnd(error);
  }

  /** A line of the head, for each of the answers on the way. */
  void readHead(std::string line) {
    activeAtNs = nowNs();
    if (isAnswered || isEnded) return;
    while (!line.empty() && (line.back() == '\n' || line.back() == '\r')) line.pop_back();
    if (line.empty()) {
      handleHead();
    } else if (line.compare(0, 5, "HTTP/") == 0) {
      response = {};
      const size_t space = line.find(' ');
      if (space != std::string::npos) response.status = atoi(line.c_str() + space);
    } else if (const size_t colon = line.find(':'); colon != std::string::npos) {
      std::string name = line.substr(0, colon);
      for (char& c : name) c = static_cast<char>(tolower(static_cast<unsigned char>(c)));
      const size_t start = std::min(line.find_first_not_of(" \t", colon + 1), line.size());
      const size_t end = line.find_last_not_of(" \t");
      addHeader(response, name, end >= start && end != std::string::npos ? line.substr(start, end + 1 - start) : "");
    }
  }

  static void addHeader(HttpResponse& response, const std::string& name, const std::string& value) {
    for (auto& [known, all] : response.headers) {
      if (known != name) continue;
      all += ", " + value;
      return;
    }
    response.headers.emplace_back(name, value);
  }

  void handleHead() {
    if (response.status < 200) return;
    next = redirected(original, current, response.status, response.header("location"));
    if (next) return;
    isAnswered = true;
    const std::string length = response.header("content-length");
    // Of a text that libcurl unpacks, this is not the length.
    if (!length.empty() && response.header("content-encoding").empty()) response.length = strtoll(length.c_str(), nullptr, 10);
    isRefused = !handler.onResponse(response);
  }

  bool readBody(const char* data, size_t size) {
    activeAtNs = nowNs();
    if (isEnded || isRefused || isCancelled.load(std::memory_order_acquire)) return false;
    if (next) return (skipped += size) <= kRedirectText;
    handler.onData(data, size);
    return true;
  }
};

/** Where the system asks for a proxy only in its settings and not in the environment. */
class Proxies {
 public:
  /** What is known by now. */
  std::optional<std::string> find(const std::string& origin) {
    const std::lock_guard<std::mutex> lock(mutex_);
    const auto known = known_.find(origin);
    if (known == known_.end() || nowNs() - known->second.second > kProxyNs) return std::nullopt;
    return known->second.first;
  }

  /** Asks the system on a thread of its own, once at a time. */
  void ask(const std::string& origin) {
    {
      const std::lock_guard<std::mutex> lock(mutex_);
      if (std::find(asked_.begin(), asked_.end(), origin) != asked_.end()) return;
      asked_.push_back(origin);
    }
    std::thread([this, origin] {
      std::string proxy = portalProxy(origin + "/");
      // What browsers call socks looks names up at the proxy.
      if (proxy.compare(0, 8, "socks://") == 0) proxy = "socks5h://" + proxy.substr(8);
      {
        const std::lock_guard<std::mutex> lock(mutex_);
        known_[origin] = {std::move(proxy), nowNs()};
        asked_.erase(std::find(asked_.begin(), asked_.end(), origin));
      }
      CurlTransfer::wake();
    }).detach();
  }

  /** libcurl reads these itself. */
  static bool areInEnvironment() {
    for (const char* name : {"http_proxy", "https_proxy", "HTTPS_PROXY", "all_proxy", "ALL_PROXY"}) {
      const char* value = getenv(name);
      if (value && *value) return true;
    }
    return false;
  }

 private:
  std::mutex mutex_;
  std::unordered_map<std::string, std::pair<std::string, int64_t>> known_;
  std::vector<std::string> asked_;
};

bool isThisComputer(const std::string& host) { return host == "localhost" || host == "[::1]" || host.compare(0, 4, "127.") == 0; }

class CurlThread {
 public:
  static CurlThread& shared() {
    // It is there until the process ends.
    static CurlThread& thread = *new CurlThread;
    return thread;
  }

  void add(std::shared_ptr<CurlTransfer> transfer) {
    {
      const std::lock_guard<std::mutex> lock(mutex_);
      added_.push_back(std::move(transfer));
    }
    wake();
  }

  void wake() { curl().multi_wakeup(multi_); }

 private:
  CurlThread() : multi_(curl().multi_init()) { std::thread([this] { run(); }).detach(); }

  void run() {
    prepareThread("PixelPlayer net");
    // A connection that breaks off while TLS writes to it must not end the app.
    sigset_t pipe;
    sigemptyset(&pipe);
    sigaddset(&pipe, SIGPIPE);
    pthread_sigmask(SIG_BLOCK, &pipe, nullptr);
    for (;;) {
      {
        const std::lock_guard<std::mutex> lock(mutex_);
        for (auto& transfer : added_) {
          transfer->activeAtNs = nowNs();
          transfers_.push_back(std::move(transfer));
        }
        added_.clear();
      }
      int count;
      curl().multi_perform(multi_, &count);
      while (const CURLMsg* message = curl().multi_info_read(multi_, &count)) {
        if (message->msg == CURLMSG_DONE) finish(message->easy_handle, message->data.result);
      }
      const int64_t now = nowNs();
      int64_t next = INT64_MAX;
      for (size_t i = 0; i < transfers_.size();) {
        // It stays alive while its handler lets go of it.
        const std::shared_ptr<CurlTransfer> transfer = transfers_[i];
        if (keep(*transfer, now)) {
          if (!transfer->isEnded) next = std::min(next, transfer->deadlineNs());
          i++;
        } else {
          transfers_.erase(transfers_.begin() + static_cast<std::ptrdiff_t>(i));
        }
      }
      // For one that is only left to libcurl, its end is waited for like any other.
      const int64_t ms = next == INT64_MAX ? INT32_MAX : std::max<int64_t>(0, next - now) / 1'000'000 + 1;
      curl().multi_poll(multi_, nullptr, 0, static_cast<int>(std::min<int64_t>(ms, INT32_MAX)), nullptr);
    }
  }

  /** False when it is over and nothing is left of it. */
  bool keep(CurlTransfer& transfer, int64_t now) {
    if (!transfer.isEnded) {
      if (transfer.isCancelled.load(std::memory_order_acquire)) {
        transfer.end(HttpError::kCancelled);
      } else if (now >= transfer.deadlineNs()) {
        transfer.end(HttpError::kTimeout);
      } else if (!transfer.isStarted) {
        start(transfer);
      }
    }
    if (!transfer.isEnded) return true;
    if (transfer.isStarted && !transfer.hasAddress) return true;
    if (transfer.isStarted) curl().multi_remove_handle(multi_, transfer.easy);
    return false;
  }

  /** Once the proxy is known. */
  void start(CurlTransfer& transfer) {
    const Url url = *Url::parse(transfer.current.url);
    std::optional<std::string> proxy;
    if (isThisComputer(url.host)) {
      proxy = "";
    } else if (!Proxies::areInEnvironment()) {
      proxy = proxies_.find(url.origin());
      if (!proxy) {
        proxies_.ask(url.origin());
        return;
      }
    }
    if (!transfer.easy) transfer.easy = curl().easy_init();
    CURL* easy = transfer.easy;
    curl().easy_reset(easy);
    curl().slist_free_all(transfer.headers);
    transfer.headers = nullptr;
    const auto set = [easy](CURLoption option, auto value) { curl().easy_setopt(easy, option, value); };
    const HttpRequest& request = transfer.current;
    set(CURLOPT_URL, url.text().c_str());
    if (proxy) set(CURLOPT_PROXY, proxy->c_str());
    set(CURLOPT_USERAGENT, "PixelPlayer (Linux)");
    set(CURLOPT_NOSIGNAL, 1L);
    set(CURLOPT_SUPPRESS_CONNECT_HEADERS, 1L);
    // The time that counts is the one without an answer, which is counted here.
    set(CURLOPT_CONNECTTIMEOUT, 24 * 3600L);
    const bool isPost = request.method == "POST" || !request.body.empty();
    if (isPost) {
      set(CURLOPT_POSTFIELDSIZE_LARGE, static_cast<curl_off_t>(request.body.size()));
      set(CURLOPT_POSTFIELDS, request.body.data());
    }
    if (request.method == "HEAD") set(CURLOPT_NOBODY, 1L);
    if (request.method != (isPost ? "POST" : "GET") && request.method != "HEAD") set(CURLOPT_CUSTOMREQUEST, request.method.c_str());
    bool takesAnyEncoding = true;
    const auto addHeader = [&](const std::string& line) { transfer.headers = curl().slist_append(transfer.headers, line.c_str()); };
    for (const auto& [name, value] : request.headers) {
      if (strcasecmp(name.c_str(), "Accept-Encoding") == 0) takesAnyEncoding = false;
      // This is how libcurl knows an empty one from one that it should leave out.
      addHeader(value.empty() ? name + ";" : name + ": " + value);
    }
    addHeader("Expect:");
    set(CURLOPT_HTTPHEADER, transfer.headers);
    if (takesAnyEncoding) set(CURLOPT_ACCEPT_ENCODING, "");
    set(CURLOPT_PRIVATE, &transfer);
    set(CURLOPT_HEADERDATA, &transfer);
    set(CURLOPT_HEADERFUNCTION, +[](char* data, size_t size, size_t count, void* self) {
      static_cast<CurlTransfer*>(self)->readHead(std::string(data, size * count));
      return static_cast<CurlTransfer*>(self)->isRefused ? 0 : size * count;
    });
    set(CURLOPT_WRITEDATA, &transfer);
    set(CURLOPT_WRITEFUNCTION, +[](char* data, size_t size, size_t count, void* self) {
      return static_cast<CurlTransfer*>(self)->readBody(data, size * count) ? size * count : 0;
    });
    // The first is not called for a connection that is used again, the second by no old version.
    set(CURLOPT_SOCKOPTDATA, &transfer);
    set(CURLOPT_SOCKOPTFUNCTION, +[](void* self, curl_socket_t, curlsocktype) {
      static_cast<CurlTransfer*>(self)->hasAddress = true;
      return static_cast<int>(CURL_SOCKOPT_OK);
    });
    set(CURLOPT_PREREQDATA, &transfer);
    set(CURLOPT_PREREQFUNCTION, +[](void* self, char*, char*, int, int) {
      static_cast<CurlTransfer*>(self)->hasAddress = true;
      return static_cast<int>(CURL_PREREQFUNC_OK);
    });
    transfer.isStarted = true;
    curl().multi_add_handle(multi_, easy);
  }

  void finish(CURL* easy, CURLcode code) {
    CurlTransfer* transfer = nullptr;
    curl().easy_getinfo(easy, CURLINFO_PRIVATE, &transfer);
    curl().multi_remove_handle(multi_, easy);
    transfer->isStarted = false;
    if (transfer->isEnded) return;
    if (transfer->isCancelled.load(std::memory_order_acquire) || transfer->isRefused) {
      transfer->end(HttpError::kCancelled);
    } else if (transfer->next && (code == CURLE_OK || code == CURLE_WRITE_ERROR)) {
      if (++transfer->steps > kMaxRedirects) {
        transfer->end(HttpError::kOther);
        return;
      }
      transfer->current = *std::exchange(transfer->next, std::nullopt);
      transfer->hasAddress = false;
      transfer->skipped = 0;
      transfer->activeAtNs = nowNs();
    } else {
      transfer->end(errorOf(code));
    }
  }

  CURLM* const multi_;
  Proxies proxies_;
  std::mutex mutex_;
  std::vector<std::shared_ptr<CurlTransfer>> added_;
  /** Only for the thread. */
  std::vector<std::shared_ptr<CurlTransfer>> transfers_;
};

void CurlTransfer::wake() { CurlThread::shared().wake(); }

class NoTransfer final : public HttpTransfer {
  void cancel() override {}
};

}  // namespace

std::shared_ptr<HttpTransfer> startHttp(const HttpRequest& request, HttpHandler handler) {
  HttpError error = check(request);
  if (error == HttpError::kNone && !curl().isComplete()) {
    fprintf(stderr, "Servers: libcurl.so.4 is missing\n");
    error = HttpError::kOther;
  }
  if (error != HttpError::kNone) {
    std::thread([handler = std::move(handler), error] { handler.onEnd(error); }).detach();
    return std::make_shared<NoTransfer>();
  }
  auto transfer = std::make_shared<CurlTransfer>(request, std::move(handler));
  CurlThread::shared().add(transfer);
  return transfer;
}

}  // namespace pixelplayer
