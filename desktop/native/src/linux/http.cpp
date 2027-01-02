#include "http.h"

#include <thread>

namespace pixelplayer {

std::shared_ptr<HttpTransfer> startHttp(const HttpRequest&, HttpHandler handler) {
  struct NoTransfer final : HttpTransfer {
    void cancel() override {}
  };
  std::thread([handler = std::move(handler)] { handler.onEnd(HttpError::kOther); }).detach();
  return std::make_shared<NoTransfer>();
}

}  // namespace pixelplayer
