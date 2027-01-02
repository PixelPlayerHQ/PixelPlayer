#include <condition_variable>

#include "http.h"
#include "jni_util.h"

namespace pixelplayer {

/** Names and values, each with a zero behind it. */
HttpHeaders httpHeaders(const std::string& text) {
  HttpHeaders headers;
  for (size_t at = 0; at < text.size();) {
    const size_t name = text.find('\0', at);
    if (name == std::string::npos) break;
    const size_t value = text.find('\0', name + 1);
    if (value == std::string::npos) break;
    headers.emplace_back(text.substr(at, name - at), text.substr(name + 1, value - name - 1));
    at = value + 1;
  }
  return headers;
}

namespace {

/** One request whose whole answer is waited for. */
class Call : public std::enable_shared_from_this<Call> {
 public:
  explicit Call(HttpRequest request) : request_(std::move(request)) {}

  HttpError run(size_t maxBytes) {
    std::unique_lock<std::mutex> lock(mutex_);
    if (isCancelled_) return HttpError::kCancelled;
    HttpHandler handler;
    // The handler holds on to this until the end, which always comes.
    handler.onResponse = [self = shared_from_this()](const HttpResponse& response) {
      const std::lock_guard<std::mutex> guard(self->mutex_);
      self->response = response;
      return true;
    };
    handler.onData = [self = shared_from_this(), maxBytes](const char* data, size_t size) {
      const std::lock_guard<std::mutex> guard(self->mutex_);
      if (self->body.size() + size > maxBytes) {
        self->isTooLarge_ = true;
        self->transfer_->cancel();
      } else {
        self->body.append(data, size);
      }
    };
    handler.onEnd = [self = shared_from_this()](HttpError error) {
      const std::lock_guard<std::mutex> guard(self->mutex_);
      self->error_ = self->isTooLarge_ ? HttpError::kOther : error;
      self->isDone_ = true;
      self->ended_.notify_all();
    };
    transfer_ = startHttp(request_, std::move(handler));
    ended_.wait(lock, [this] { return isDone_; });
    return error_;
  }

  void cancel() {
    const std::lock_guard<std::mutex> lock(mutex_);
    isCancelled_ = true;
    if (transfer_) transfer_->cancel();
  }

  HttpResponse response;
  std::string body;

 private:
  const HttpRequest request_;
  std::mutex mutex_;
  std::condition_variable ended_;
  std::shared_ptr<HttpTransfer> transfer_;
  HttpError error_ = HttpError::kNone;
  bool isCancelled_ = false;
  bool isTooLarge_ = false;
  bool isDone_ = false;
};

Registry<Call> calls;

}  // namespace

}  // namespace pixelplayer

using namespace pixelplayer;

#define HTTP(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_server_NativeHttp_##name

extern "C" {

HTTP(jlong, newCall)(JNIEnv* env, jclass, jbyteArray method, jbyteArray url, jbyteArray headers, jbyteArray body, jint timeoutSeconds) {
  HttpRequest request;
  request.method = fromJava(env, method);
  request.url = fromJava(env, url);
  request.headers = httpHeaders(fromJava(env, headers));
  if (body) request.body = fromJava(env, body);
  request.timeoutSeconds = timeoutSeconds;
  return calls.add(std::make_shared<Call>(std::move(request)));
}

/** Waits for the answer. The call is used up then. */
HTTP(jbyteArray, execute)(JNIEnv* env, jclass, jlong id, jlong maxBytes) {
  const auto call = calls.find(id);
  Writer writer;
  const HttpError error = call ? call->run(static_cast<size_t>(maxBytes)) : HttpError::kCancelled;
  calls.remove(id);
  writer.put(static_cast<int32_t>(error));
  if (error == HttpError::kNone) {
    writer.put<int32_t>(call->response.status).put(static_cast<int32_t>(call->response.headers.size()));
    for (const auto& [name, value] : call->response.headers) writer.put(name).put(value);
    writer.put(call->body);
  }
  return toJava(env, writer.data());
}

/** Also lets go of a call that was never executed, with the login in it. */
HTTP(void, cancel)(JNIEnv*, jclass, jlong id) {
  if (const auto call = calls.remove(id)) call->cancel();
}

}  // extern "C"
