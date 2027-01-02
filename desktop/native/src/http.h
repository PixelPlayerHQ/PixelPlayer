#pragma once

#include <cstdint>
#include <functional>
#include <memory>
#include <string>
#include <utility>
#include <vector>

namespace pixelplayer {

using HttpHeaders = std::vector<std::pair<std::string, std::string>>;

struct HttpRequest {
  std::string method = "GET";
  std::string url;
  HttpHeaders headers;
  std::string body;
  /** A server that sends nothing for so long counts as lost. */
  int timeoutSeconds = 15;
};

struct HttpResponse {
  int status = 0;
  /** With names in lower case. */
  HttpHeaders headers;
  /** Of the body, -1 if the server did not say. */
  int64_t length = -1;

  std::string header(const std::string& name) const;
};

/** Reads names and values, each with a zero behind it. */
HttpHeaders httpHeaders(const std::string& text);

/** Why there is no answer, or only a part of one. The numbers are known to Http.kt. */
enum class HttpError {
  kNone = 0,
  kOffline = 1,
  kNoHost = 2,
  kNoConnection = 3,
  kTimeout = 4,
  kLost = 5,
  kUntrusted = 6,
  kInvalidUrl = 7,
  kCancelled = 8,
  kOther = 9,
};

/** A text for logs. It never holds the address, which may carry a password. */
const char* errorText(HttpError error);

/** What comes back from a request. All calls come from one thread, one at a time. */
struct HttpHandler {
  /** False when the body is not wanted. */
  std::function<bool(const HttpResponse&)> onResponse;
  std::function<void(const char* data, size_t size)> onData;
  /** The last call, once. */
  std::function<void(HttpError)> onEnd;
};

class HttpTransfer {
 public:
  virtual ~HttpTransfer() = default;
  /** The handler still hears of the end. */
  virtual void cancel() = 0;
};

/**
 * Sends [request] with the network of the system: its certificates, proxies and VPNs. Nothing is
 * cached or kept on disk, no cookies either. Returns at once.
 */
std::shared_ptr<HttpTransfer> startHttp(const HttpRequest& request, HttpHandler handler);

}  // namespace pixelplayer
