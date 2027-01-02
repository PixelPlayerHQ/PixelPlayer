#include "http_redirect.h"

#include <algorithm>
#include <cstdio>
#include <cstdlib>

namespace pixelplayer {

namespace {

std::string lowerCase(std::string text) {
  for (char& c : text) {
    if (c >= 'A' && c <= 'Z') c = static_cast<char>(c + ('a' - 'A'));
  }
  return text;
}

/** Keeps what is escaped already. */
std::string escaped(const std::string& target) {
  std::string result;
  for (const char c : target) {
    const auto byte = static_cast<unsigned char>(c);
    if (byte > ' ' && byte < 0x7f && c != '"' && c != '<' && c != '>') {
      result += c;
      continue;
    }
    char code[4];
    snprintf(code, sizeof code, "%%%02X", byte);
    result += code;
  }
  return result;
}

/** Takes the . and .. out of a path. */
std::string straightened(const std::string& path) {
  std::string result;
  for (size_t at = 0; at < path.size();) {
    const size_t end = std::min(path.find('/', at + 1), path.size());
    const std::string part = path.substr(at, end - at);
    const bool isLast = end == path.size();
    if (part == "/." || part == "/..") {
      if (part == "/..") result.resize(result.empty() ? 0 : result.rfind('/'));
      if (isLast) result += '/';
    } else {
      result += part;
    }
    at = end;
  }
  return result;
}

/** What [location] means to who asked for [base]. */
std::optional<Url> resolve(const Url& base, const std::string& location) {
  const size_t colon = location.find(':');
  if (colon != std::string::npos && colon < location.find_first_of("/?#")) return Url::parse(location);
  if (location.compare(0, 2, "//") == 0) return Url::parse((base.isSecure ? "https:" : "http:") + location);
  const std::string relative = location.substr(0, location.find('#'));
  const std::string path = base.target.substr(0, base.target.find('?'));
  Url url = base;
  if (relative.empty()) return url;
  const size_t query = std::min(relative.find('?'), relative.size());
  if (query == 0) {
    url.target = escaped(path + relative);
  } else {
    const std::string folder = relative[0] == '/' ? "" : path.substr(0, path.rfind('/') + 1);
    url.target = escaped(straightened(folder + relative.substr(0, query)) + relative.substr(query));
  }
  return url;
}

/**
 * Whether what was meant for [original] may go to [url]: to the same host, scheme and port, or from
 * http://server to https://server, where a login still has to be a POST with its body.
 */
bool isSameServer(const Url& original, const Url& url) {
  if (original.host != url.host) return false;
  if (original.isSecure == url.isSecure) return original.port == url.port;
  return !original.isSecure && original.port == 80 && url.port == 443;
}

}  // namespace

std::optional<Url> Url::parse(const std::string& text) {
  const size_t colon = text.find("://");
  if (colon == std::string::npos) return std::nullopt;
  const std::string scheme = lowerCase(text.substr(0, colon));
  if (scheme != "http" && scheme != "https") return std::nullopt;
  Url url;
  url.isSecure = scheme == "https";
  url.port = url.isSecure ? 443 : 80;
  const size_t start = colon + 3;
  const size_t end = std::min(text.find_first_of("/?#", start), text.size());
  std::string server = text.substr(start, end - start);
  server.erase(0, server.rfind('@') + 1);
  const size_t port = server.find(':', server[0] == '[' ? std::min(server.find(']'), server.size()) : 0);
  if (port != std::string::npos) {
    if (port + 1 < server.size()) {
      char* rest;
      const long number = strtol(server.c_str() + port + 1, &rest, 10);
      if (*rest || number <= 0 || number > 65'535) return std::nullopt;
      url.port = static_cast<int>(number);
    }
    server.resize(port);
  }
  const bool isOdd = std::any_of(server.begin(), server.end(), [](char c) { return static_cast<unsigned char>(c) <= ' ' || c == '%' || c == '\\'; });
  if (server.empty() || isOdd) return std::nullopt;
  url.host = lowerCase(server);
  const std::string target = escaped(text.substr(end, text.find('#', end) - end));
  url.target = target.empty() || target[0] != '/' ? "/" + target : target;
  return url;
}

std::string Url::origin() const {
  std::string text = (isSecure ? "https://" : "http://") + host;
  if (port != (isSecure ? 443 : 80)) text += ":" + std::to_string(port);
  return text;
}

HttpError check(const HttpRequest& request) {
  if (!Url::parse(request.url)) return HttpError::kInvalidUrl;
  const auto isOdd = [](const std::string& text) { return text.find_first_of(std::string("\r\n\0", 3)) != std::string::npos; };
  if (isOdd(request.method)) return HttpError::kOther;
  for (const auto& [name, value] : request.headers) {
    if (name.empty() || name.find(':') != std::string::npos || isOdd(name) || isOdd(value)) return HttpError::kOther;
  }
  return HttpError::kNone;
}

std::optional<HttpRequest> redirected(const HttpRequest& original, const HttpRequest& current, int status, const std::string& location) {
  if (status != 301 && status != 302 && status != 303 && status != 307 && status != 308) return std::nullopt;
  const std::optional<Url> first = Url::parse(original.url), from = Url::parse(current.url);
  if (location.empty() || !first || !from) return std::nullopt;
  const std::optional<Url> to = resolve(*from, location);
  if (!to || (from->isSecure && !to->isSecure)) return std::nullopt;
  HttpRequest next = original;
  next.url = to->text();
  if (isSameServer(*first, *to)) {
    if (status == 303) {
      next.body.clear();
      if (next.method != "HEAD") next.method = "GET";
    }
    return next;
  }
  if (!original.body.empty()) return std::nullopt;
  // As browsers do it.
  const bool becomesGet = status == 303 ? current.method != "HEAD" : status < 303 && current.method == "POST";
  next.method = becomesGet ? "GET" : current.method;
  next.headers.erase(std::remove_if(next.headers.begin(), next.headers.end(),
                                    [](const auto& header) { return lowerCase(header.first) == "authorization"; }),
                     next.headers.end());
  return next;
}

}  // namespace pixelplayer
