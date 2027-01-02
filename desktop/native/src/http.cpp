#include "http.h"

namespace pixelplayer {

std::string HttpResponse::header(const std::string &name) const {
  for (const auto &[key, value] : headers) {
    if (key == name) return value;
  }
  return {};
}

const char *errorText(HttpError error) {
  switch (error) {
    case HttpError::kNone: return "no error";
    case HttpError::kOffline: return "this computer is offline";
    case HttpError::kNoHost: return "the server was not found";
    case HttpError::kNoConnection: return "the server does not answer";
    case HttpError::kTimeout: return "the server takes too long";
    case HttpError::kLost: return "the connection was lost";
    case HttpError::kUntrusted: return "no trusted secure connection";
    case HttpError::kInvalidUrl: return "not a valid address";
    case HttpError::kCancelled: return "cancelled";
    case HttpError::kOther: break;
  }
  return "the request failed";
}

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

}  // namespace pixelplayer
