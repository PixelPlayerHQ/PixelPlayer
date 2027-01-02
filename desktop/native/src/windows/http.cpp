#include <winsock2.h>

#include <ws2ipdef.h>

#include <iphlpapi.h>
#include <winhttp.h>

#include <algorithm>
#include <chrono>
#include <condition_variable>
#include <cstdlib>
#include <deque>
#include <memory>
#include <mutex>
#include <optional>
#include <string>
#include <thread>
#include <unordered_map>
#include <utility>
#include <vector>

#include "http.h"
#include "http_redirect.h"
#include "platform.h"
#include "text.h"

// WinHTTP with the certificates and the proxies of Windows. It works on threads of its own and only
// leaves a note here; one thread reads these and talks to the handlers. It sleeps without them.

namespace pixelplayer {

namespace {

constexpr DWORD kBuffer = 64 << 10;
/** WINHTTP_AUTOLOGON_SECURITY_LEVEL_PROXY_ONLY, which older headers lack. */
constexpr DWORD kAutologonProxyOnly = 3;

/** No network but the one inside this computer. */
bool isOffline() {
  NL_NETWORK_CONNECTIVITY_HINT hint = {};
  return GetNetworkConnectivityHint(&hint) == NO_ERROR && hint.ConnectivityLevel == NetworkConnectivityLevelHintNone;
}

HttpError errorOf(DWORD error) {
  switch (error) {
    case ERROR_WINHTTP_NAME_NOT_RESOLVED: return isOffline() ? HttpError::kOffline : HttpError::kNoHost;
    case ERROR_WINHTTP_CANNOT_CONNECT: return isOffline() ? HttpError::kOffline : HttpError::kNoConnection;
    case ERROR_WINHTTP_TIMEOUT: return HttpError::kTimeout;
    case ERROR_WINHTTP_CONNECTION_ERROR:
    case ERROR_WINHTTP_INVALID_SERVER_RESPONSE: return HttpError::kLost;
    case ERROR_WINHTTP_SECURE_FAILURE:
    case ERROR_WINHTTP_CLIENT_AUTH_CERT_NEEDED: return HttpError::kUntrusted;
    case ERROR_WINHTTP_INVALID_URL:
    case ERROR_WINHTTP_UNRECOGNIZED_SCHEME: return HttpError::kInvalidUrl;
    case ERROR_WINHTTP_OPERATION_CANCELLED: return HttpError::kCancelled;
    default: return HttpError::kOther;
  }
}

class WinTransfer;

/** One request to WinHTTP, which may use it until it says that it is closed. */
struct Exchange {
  HINTERNET connection = nullptr;
  HINTERNET request = nullptr;
  /** Null once nobody wants to hear of it. */
  std::shared_ptr<WinTransfer> transfer;
  /** What is sent has to stay, and what comes needs a place. */
  HttpRequest message;
  std::vector<char> buffer;
};

struct Note {
  enum Kind { kAdded, kCancelled, kSent, kHead, kData, kFailed, kClosed } kind;
  std::shared_ptr<WinTransfer> transfer;
  Exchange* exchange = nullptr;
  /** The size or the error. */
  DWORD value = 0;
};

class WinThread {
 public:
  static WinThread& shared() {
    // It is there until the process ends.
    static WinThread& thread = *new WinThread;
    return thread;
  }

  void leave(Note note) {
    {
      const std::lock_guard<std::mutex> lock(mutex_);
      notes_.push_back(std::move(note));
    }
    arrived_.notify_one();
  }

 private:
  WinThread();
  void run();
  void handle(Note& note);
  void start(const std::shared_ptr<WinTransfer>& transfer);
  void readHead(Exchange& exchange);
  void readMore(Exchange& exchange);
  void finish(Exchange& exchange);
  void end(const std::shared_ptr<WinTransfer>& transfer, HttpError error);
  void close(Exchange& exchange);

  HINTERNET session_;
  std::mutex mutex_;
  std::condition_variable arrived_;
  std::deque<Note> notes_;
  /** Only for the thread: what is not over. */
  std::vector<std::shared_ptr<WinTransfer>> transfers_;
};

class WinTransfer final : public HttpTransfer, public std::enable_shared_from_this<WinTransfer> {
 public:
  WinTransfer(const HttpRequest& request, HttpHandler handler) : original(request), current(request), handler(std::move(handler)) {}

  void cancel() override { WinThread::shared().leave({Note::kCancelled, shared_from_this()}); }

  int64_t deadlineNs() const { return activeAtNs + original.timeoutSeconds * int64_t{1'000'000'000}; }

  // Only for the thread.
  const HttpRequest original;
  HttpRequest current;
  const HttpHandler handler;
  Exchange* exchange = nullptr;
  int steps = 0;
  int64_t activeAtNs = 0;
  /** Still to come, if the server said how much. */
  int64_t missing = -1;
  bool isEnded = false;
};

void CALLBACK onStatus(HINTERNET, DWORD_PTR context, DWORD status, void* information, DWORD size) {
  auto* exchange = reinterpret_cast<Exchange*>(context);
  if (!exchange) return;
  Note note{Note::kClosed, nullptr, exchange};
  switch (status) {
    case WINHTTP_CALLBACK_STATUS_SENDREQUEST_COMPLETE: note.kind = Note::kSent; break;
    case WINHTTP_CALLBACK_STATUS_HEADERS_AVAILABLE: note.kind = Note::kHead; break;
    case WINHTTP_CALLBACK_STATUS_READ_COMPLETE:
      note.kind = Note::kData;
      note.value = size;
      break;
    case WINHTTP_CALLBACK_STATUS_REQUEST_ERROR:
      note.kind = Note::kFailed;
      note.value = static_cast<WINHTTP_ASYNC_RESULT*>(information)->dwError;
      break;
    case WINHTTP_CALLBACK_STATUS_HANDLE_CLOSING: break;
    default: return;
  }
  WinThread::shared().leave(std::move(note));
}

bool setOption(HINTERNET handle, DWORD option, DWORD value) { return WinHttpSetOption(handle, option, &value, sizeof value); }

std::wstring rawHeaders(HINTERNET request) {
  DWORD size = 0;
  WinHttpQueryHeaders(request, WINHTTP_QUERY_RAW_HEADERS_CRLF, WINHTTP_HEADER_NAME_BY_INDEX, nullptr, &size, WINHTTP_NO_HEADER_INDEX);
  std::wstring headers(size / sizeof(wchar_t), L'\0');
  if (!WinHttpQueryHeaders(request, WINHTTP_QUERY_RAW_HEADERS_CRLF, WINHTTP_HEADER_NAME_BY_INDEX, headers.data(), &size, WINHTTP_NO_HEADER_INDEX)) return {};
  headers.resize(size / sizeof(wchar_t));
  return headers;
}

HttpResponse readResponse(HINTERNET request) {
  HttpResponse response;
  DWORD status = 0, size = sizeof status;
  WinHttpQueryHeaders(request, WINHTTP_QUERY_STATUS_CODE | WINHTTP_QUERY_FLAG_NUMBER, WINHTTP_HEADER_NAME_BY_INDEX, &status, &size, WINHTTP_NO_HEADER_INDEX);
  response.status = static_cast<int>(status);
  const std::string lines = narrow(rawHeaders(request));
  for (size_t at = lines.find("\r\n"); at != std::string::npos && at + 2 < lines.size();) {
    const size_t start = at + 2;
    at = lines.find("\r\n", start);
    const std::string line = lines.substr(start, at == std::string::npos ? at : at - start);
    const size_t colon = line.find(':');
    if (colon == std::string::npos) continue;
    std::string name = line.substr(0, colon);
    for (char& c : name) c = static_cast<char>(tolower(static_cast<unsigned char>(c)));
    const size_t value = std::min(line.find_first_not_of(" \t", colon + 1), line.size());
    const auto known = std::find_if(response.headers.begin(), response.headers.end(), [&](const auto& header) { return header.first == name; });
    if (known != response.headers.end()) {
      known->second += ", " + line.substr(value);
    } else {
      response.headers.emplace_back(name, line.substr(value));
    }
  }
  const std::string length = response.header("content-length");
  // Of a text that WinHTTP unpacks, this is not the length.
  if (!length.empty() && response.header("content-encoding").empty()) response.length = strtoll(length.c_str(), nullptr, 10);
  return response;
}

WinThread::WinThread() {
  session_ = WinHttpOpen(L"PixelPlayer (Windows)", WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY, WINHTTP_NO_PROXY_NAME, WINHTTP_NO_PROXY_BYPASS, WINHTTP_FLAG_ASYNC);
  // The time that counts is the one without an answer, which is counted here.
  WinHttpSetTimeouts(session_, 0, 0, 0, 0);
  setOption(session_, WINHTTP_OPTION_RECEIVE_RESPONSE_TIMEOUT, INFINITE);
  setOption(session_, WINHTTP_OPTION_ENABLE_HTTP_PROTOCOL, WINHTTP_PROTOCOL_FLAG_HTTP2);
  setOption(session_, WINHTTP_OPTION_IPV6_FAST_FALLBACK, TRUE);
  WinHttpSetStatusCallback(session_, onStatus, WINHTTP_CALLBACK_FLAG_ALL_COMPLETIONS | WINHTTP_CALLBACK_FLAG_HANDLES, 0);
  std::thread([this] { run(); }).detach();
}

void WinThread::run() {
  prepareThread("PixelPlayer network");
  for (;;) {
    std::deque<Note> notes;
    {
      std::unique_lock<std::mutex> lock(mutex_);
      int64_t next = INT64_MAX;
      for (const auto& transfer : transfers_) next = std::min(next, transfer->deadlineNs());
      const auto hasNotes = [this] { return !notes_.empty(); };
      if (next == INT64_MAX) {
        arrived_.wait(lock, hasNotes);
      } else {
        arrived_.wait_for(lock, std::chrono::nanoseconds(std::max<int64_t>(0, next - nowNs())), hasNotes);
      }
      notes.swap(notes_);
    }
    for (Note& note : notes) handle(note);
    const int64_t now = nowNs();
    // Ending one takes it out of the list.
    for (const auto& transfer : std::vector<std::shared_ptr<WinTransfer>>(transfers_)) {
      if (now >= transfer->deadlineNs()) end(transfer, HttpError::kTimeout);
    }
  }
}

void WinThread::handle(Note& note) {
  switch (note.kind) {
    case Note::kAdded:
      transfers_.push_back(note.transfer);
      start(note.transfer);
      return;
    case Note::kCancelled: end(note.transfer, HttpError::kCancelled); return;
    case Note::kClosed: delete note.exchange; return;
    default: break;
  }
  Exchange& exchange = *note.exchange;
  if (!exchange.transfer) return;
  WinTransfer& transfer = *exchange.transfer;
  transfer.activeAtNs = nowNs();
  if (note.kind == Note::kFailed) {
    end(exchange.transfer, errorOf(note.value));
  } else if (note.kind == Note::kSent) {
    if (!WinHttpReceiveResponse(exchange.request, nullptr)) end(exchange.transfer, errorOf(GetLastError()));
  } else if (note.kind == Note::kHead) {
    readHead(exchange);
  } else if (note.value == 0) {
    end(exchange.transfer, transfer.missing > 0 ? HttpError::kLost : HttpError::kNone);
  } else {
    if (transfer.missing >= 0) transfer.missing -= note.value;
    transfer.handler.onData(exchange.buffer.data(), note.value);
    readMore(exchange);
  }
}

void WinThread::start(const std::shared_ptr<WinTransfer>& transfer) {
  auto* exchange = new Exchange;
  exchange->transfer = transfer;
  exchange->message = transfer->current;
  transfer->exchange = exchange;
  transfer->activeAtNs = nowNs();
  const HttpRequest& message = exchange->message;
  const Url url = *Url::parse(message.url);
  wchar_t host[256];
  const std::wstring name = wide(url.host);
  // Only names with letters beyond ASCII are changed.
  const int length = IdnToAscii(0, name.c_str(), static_cast<int>(name.size()), host, ARRAYSIZE(host));
  const std::wstring server = length > 0 ? std::wstring(host, static_cast<size_t>(length)) : name;
  exchange->connection = WinHttpConnect(session_, server.c_str(), static_cast<INTERNET_PORT>(url.port), 0);
  if (exchange->connection) {
    const DWORD flags = WINHTTP_FLAG_ESCAPE_DISABLE | WINHTTP_FLAG_ESCAPE_DISABLE_QUERY | (url.isSecure ? WINHTTP_FLAG_SECURE : 0);
    LPCWSTR everything[] = {L"*/*", nullptr};
    exchange->request = WinHttpOpenRequest(exchange->connection, wide(message.method).c_str(), wide(url.target).c_str(), nullptr, WINHTTP_NO_REFERER, everything, flags);
  }
  if (!exchange->request) {
    const DWORD error = GetLastError();
    end(transfer, errorOf(error));
    delete exchange;
    return;
  }
  const auto context = reinterpret_cast<DWORD_PTR>(exchange);
  WinHttpSetOption(exchange->request, WINHTTP_OPTION_CONTEXT_VALUE, const_cast<DWORD_PTR*>(&context), sizeof context);
  setOption(exchange->request, WINHTTP_OPTION_DISABLE_FEATURE, WINHTTP_DISABLE_COOKIES | WINHTTP_DISABLE_REDIRECTS);
  // Only a proxy may learn who is signed in to Windows, where Windows knows that difference.
  if (!setOption(exchange->request, WINHTTP_OPTION_AUTOLOGON_POLICY, kAutologonProxyOnly)) {
    setOption(exchange->request, WINHTTP_OPTION_AUTOLOGON_POLICY, WINHTTP_AUTOLOGON_SECURITY_LEVEL_HIGH);
  }
  bool takesAnyEncoding = true;
  for (const auto& [key, value] : message.headers) {
    if (_stricmp(key.c_str(), "Accept-Encoding") == 0) takesAnyEncoding = false;
    WinHttpAddRequestHeaders(exchange->request, wide(key + ": " + value).c_str(), static_cast<DWORD>(-1), WINHTTP_ADDREQ_FLAG_ADD | WINHTTP_ADDREQ_FLAG_REPLACE);
  }
  if (takesAnyEncoding) setOption(exchange->request, WINHTTP_OPTION_DECOMPRESSION, WINHTTP_DECOMPRESSION_FLAG_ALL);
  const auto size = static_cast<DWORD>(message.body.size());
  void* body = size ? const_cast<char*>(message.body.data()) : WINHTTP_NO_REQUEST_DATA;
  if (!WinHttpSendRequest(exchange->request, WINHTTP_NO_ADDITIONAL_HEADERS, 0, body, size, size, context)) end(transfer, errorOf(GetLastError()));
}

void WinThread::readHead(Exchange& exchange) {
  const std::shared_ptr<WinTransfer> transfer = exchange.transfer;
  const HttpResponse response = readResponse(exchange.request);
  auto next = redirected(transfer->original, transfer->current, response.status, response.header("location"));
  if (next) {
    close(exchange);
    if (++transfer->steps > kMaxRedirects) {
      end(transfer, HttpError::kOther);
      return;
    }
    transfer->current = std::move(*next);
    start(transfer);
    return;
  }
  transfer->missing = transfer->current.method == "HEAD" || response.status == 204 || response.status == 304 ? -1 : response.length;
  if (!transfer->handler.onResponse(response)) {
    end(transfer, HttpError::kCancelled);
    return;
  }
  exchange.buffer.resize(kBuffer);
  readMore(exchange);
}

void WinThread::readMore(Exchange& exchange) {
  if (!WinHttpReadData(exchange.request, exchange.buffer.data(), kBuffer, nullptr)) end(exchange.transfer, errorOf(GetLastError()));
}

void WinThread::end(const std::shared_ptr<WinTransfer>& keptTransfer, HttpError error) {
  // What is given here may belong to what is closed here.
  const std::shared_ptr<WinTransfer> transfer = keptTransfer;
  if (std::exchange(transfer->isEnded, true)) return;
  transfers_.erase(std::remove(transfers_.begin(), transfers_.end(), transfer), transfers_.end());
  if (transfer->exchange) close(*transfer->exchange);
  transfer->handler.onEnd(error);
}

/** WinHTTP still gives a last note about it, which frees it. */
void WinThread::close(Exchange& exchange) {
  exchange.transfer->exchange = nullptr;
  exchange.transfer.reset();
  if (exchange.request) WinHttpCloseHandle(exchange.request);
  if (exchange.connection) WinHttpCloseHandle(exchange.connection);
}

class NoTransfer final : public HttpTransfer {
  void cancel() override {}
};

}  // namespace

std::shared_ptr<HttpTransfer> startHttp(const HttpRequest& request, HttpHandler handler) {
  if (const HttpError error = check(request); error != HttpError::kNone) {
    std::thread([handler = std::move(handler), error] { handler.onEnd(error); }).detach();
    return std::make_shared<NoTransfer>();
  }
  auto transfer = std::make_shared<WinTransfer>(request, std::move(handler));
  WinThread::shared().leave({Note::kAdded, transfer});
  return transfer;
}

}  // namespace pixelplayer
