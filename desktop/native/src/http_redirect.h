#pragma once

#include <optional>
#include <string>

#include "http.h"

namespace pixelplayer {

/** What a request needs of an address that begins with http:// or https://. */
struct Url {
  bool isSecure = false;
  /** In lower case. An IPv6 address keeps its brackets. */
  std::string host;
  int port = 80;
  /** Path and query, all in ASCII. */
  std::string target = "/";

  static std::optional<Url> parse(const std::string& text);
  /** Without the target. */
  std::string origin() const;
  std::string text() const { return origin() + target; }
};

/** Reports an address, a name or a value that can't be sent as it is, before anything is sent. */
HttpError check(const HttpRequest& request);

/**
 * The request that follows the answer [status] with [location] to [current], if it was [original] at
 * first. Null when that answer is the last one. These are the rules of http.mm: a login that was sent
 * safely does not go on in clear text, and only the server it is meant for gets it.
 */
std::optional<HttpRequest> redirected(const HttpRequest& original, const HttpRequest& current, int status, const std::string& location);

/** More steps than this lead nowhere. */
constexpr int kMaxRedirects = 20;

}  // namespace pixelplayer
