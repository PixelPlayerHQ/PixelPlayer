#include "http.h"

#import <Foundation/Foundation.h>

#include <unordered_map>

namespace {

using namespace pixelplayer;

HttpError errorOf(NSError *error) {
  if (error == nil) return HttpError::kNone;
  if (![error.domain isEqualToString:NSURLErrorDomain]) return HttpError::kOther;
  switch (error.code) {
    case NSURLErrorCancelled: return HttpError::kCancelled;
    case NSURLErrorNotConnectedToInternet:
    case NSURLErrorInternationalRoamingOff:
    case NSURLErrorDataNotAllowed: return HttpError::kOffline;
    case NSURLErrorCannotFindHost:
    case NSURLErrorDNSLookupFailed: return HttpError::kNoHost;
    case NSURLErrorCannotConnectToHost: return HttpError::kNoConnection;
    case NSURLErrorTimedOut: return HttpError::kTimeout;
    case NSURLErrorNetworkConnectionLost: return HttpError::kLost;
    case NSURLErrorSecureConnectionFailed:
    case NSURLErrorServerCertificateHasBadDate:
    case NSURLErrorServerCertificateUntrusted:
    case NSURLErrorServerCertificateHasUnknownRoot:
    case NSURLErrorServerCertificateNotYetValid:
    case NSURLErrorClientCertificateRejected:
    case NSURLErrorClientCertificateRequired: return HttpError::kUntrusted;
    case NSURLErrorBadURL:
    case NSURLErrorUnsupportedURL: return HttpError::kInvalidUrl;
    default: return HttpError::kOther;
  }
}

NSString *textOf(const std::string &text) {
  return [[NSString alloc] initWithBytes:text.data() length:text.size() encoding:NSUTF8StringEncoding] ?: @"";
}

int portOf(NSURL *url) {
  if (url.port != nil) return url.port.intValue;
  return [url.scheme.lowercaseString isEqualToString:@"https"] ? 443 : 80;
}

/**
 * Whether what was meant for [original] may go to [url]: to the same host, scheme and port, or from
 * http://server to https://server, where a login still has to be a POST with its body.
 */
bool isSameServer(NSURL *original, NSURL *url) {
  if ([original.host caseInsensitiveCompare:url.host ?: @""] != NSOrderedSame) return false;
  if ([original.scheme caseInsensitiveCompare:url.scheme ?: @""] == NSOrderedSame) return portOf(original) == portOf(url);
  return portOf(original) == 80 && [url.scheme.lowercaseString isEqualToString:@"https"] && portOf(url) == 443;
}

}  // namespace

/** Hands what a task receives to its handler. */
@interface PixelPlayerHttp : NSObject <NSURLSessionDataDelegate> {
  std::unordered_map<NSUInteger, std::shared_ptr<HttpHandler>> _handlers;
}
@property(nonatomic, readonly) NSURLSession *session;
@end

@implementation PixelPlayerHttp

- (instancetype)init {
  if ((self = [super init])) {
    NSURLSessionConfiguration *configuration = NSURLSessionConfiguration.ephemeralSessionConfiguration;
    // Addresses can carry a login, so none may end up in a cache.
    configuration.URLCache = nil;
    configuration.URLCredentialStorage = nil;
    configuration.HTTPCookieStorage = nil;
    configuration.requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData;
    configuration.HTTPAdditionalHeaders = @{@"User-Agent" : @"PixelPlayer (macOS)"};
    NSOperationQueue *queue = [NSOperationQueue new];
    queue.maxConcurrentOperationCount = 1;
    queue.qualityOfService = NSQualityOfServiceUserInitiated;
    _session = [NSURLSession sessionWithConfiguration:configuration delegate:self delegateQueue:queue];
  }
  return self;
}

- (NSURLSessionDataTask *)start:(NSURLRequest *)request handler:(std::shared_ptr<HttpHandler>)handler {
  NSURLSessionDataTask *task = [_session dataTaskWithRequest:request];
  @synchronized(self) {
    _handlers[task.taskIdentifier] = std::move(handler);
  }
  [task resume];
  return task;
}

- (std::shared_ptr<HttpHandler>)handlerOf:(NSURLSessionTask *)task isLast:(BOOL)isLast {
  @synchronized(self) {
    const auto found = _handlers.find(task.taskIdentifier);
    if (found == _handlers.end()) return nullptr;
    std::shared_ptr<HttpHandler> handler = found->second;
    if (isLast) _handlers.erase(found);
    return handler;
  }
}

- (void)URLSession:(NSURLSession *)session
                          task:(NSURLSessionTask *)task
    willPerformHTTPRedirection:(NSHTTPURLResponse *)response
                    newRequest:(NSURLRequest *)request
             completionHandler:(void (^)(NSURLRequest *))completionHandler {
  (void)session;
  NSURL *from = response.URL;
  NSURL *to = request.URL;
  // A login that was sent safely must not go on in clear text.
  if ([from.scheme isEqualToString:@"https"] && ![to.scheme isEqualToString:@"https"]) {
    completionHandler(nil);
    return;
  }
  NSMutableURLRequest *next = [request mutableCopy];
  // The step before this one may already have been on another server.
  NSURLRequest *original = task.originalRequest;
  if (isSameServer(original.URL, to)) {
    if (response.statusCode != 303) {
      next.HTTPMethod = original.HTTPMethod;
      next.HTTPBody = original.HTTPBody;
    }
    [original.allHTTPHeaderFields enumerateKeysAndObjectsUsingBlock:^(NSString *name, NSString *value, BOOL *) {
      [next setValue:value forHTTPHeaderField:name];
    }];
  } else if (original.HTTPBody != nil) {
    // The system would send the body on.
    next = nil;
  } else {
    [next setValue:nil forHTTPHeaderField:@"Authorization"];
  }
  completionHandler(next);
}

- (void)URLSession:(NSURLSession *)session
              dataTask:(NSURLSessionDataTask *)task
    didReceiveResponse:(NSURLResponse *)answer
     completionHandler:(void (^)(NSURLSessionResponseDisposition))completionHandler {
  (void)session;
  const auto handler = [self handlerOf:task isLast:NO];
  HttpResponse response;
  response.length = answer.expectedContentLength;
  if ([answer isKindOfClass:NSHTTPURLResponse.class]) {
    auto *http = static_cast<NSHTTPURLResponse *>(answer);
    response.status = static_cast<int>(http.statusCode);
    for (NSString *name in http.allHeaderFields) {
      NSString *value = [http.allHeaderFields[name] description];
      response.headers.emplace_back(name.lowercaseString.UTF8String, value.UTF8String ?: "");
    }
  }
  const bool isWanted = handler && handler->onResponse(response);
  completionHandler(isWanted ? NSURLSessionResponseAllow : NSURLSessionResponseCancel);
}

- (void)URLSession:(NSURLSession *)session dataTask:(NSURLSessionDataTask *)task didReceiveData:(NSData *)data {
  (void)session;
  const auto handler = [self handlerOf:task isLast:NO];
  if (!handler) return;
  const auto &onData = handler->onData;
  [data enumerateByteRangesUsingBlock:^(const void *bytes, NSRange range, BOOL *) {
    onData(static_cast<const char *>(bytes), range.length);
  }];
}

- (void)URLSession:(NSURLSession *)session task:(NSURLSessionTask *)task didCompleteWithError:(NSError *)error {
  (void)session;
  if (const auto handler = [self handlerOf:task isLast:YES]) handler->onEnd(errorOf(error));
}

@end

namespace pixelplayer {

namespace {

class SessionTransfer final : public HttpTransfer {
 public:
  explicit SessionTransfer(NSURLSessionDataTask *task) : task_(task) {}
  void cancel() override { [task_ cancel]; }

 private:
  NSURLSessionDataTask *const task_;
};

class NoTransfer final : public HttpTransfer {
  void cancel() override {}
};

PixelPlayerHttp *http() {
  static PixelPlayerHttp *shared = [PixelPlayerHttp new];
  return shared;
}

}  // namespace

std::string HttpResponse::header(const std::string &name) const {
  for (const auto &[key, value] : headers) {
    if (key == name) return value;
  }
  return {};
}

const char *errorText(HttpError error) {
  switch (error) {
    case HttpError::kNone: return "no error";
    case HttpError::kOffline: return "this Mac is offline";
    case HttpError::kNoHost: return "the server was not found";
    case HttpError::kNoConnection: return "the server does not answer";
    case HttpError::kTimeout: return "the server takes too long";
    case HttpError::kLost: return "the connection was lost";
    case HttpError::kUntrusted: return "no trusted secure connection";
    case HttpError::kInvalidUrl: return "not a valid address";
    case HttpError::kCancelled: return "cancelled";
    case HttpError::kOther: return "the request failed";
  }
}

std::shared_ptr<HttpTransfer> startHttp(const HttpRequest &request, HttpHandler handler) {
  @autoreleasepool {
    NSURL *url = [NSURL URLWithString:textOf(request.url)];
    auto shared = std::make_shared<HttpHandler>(std::move(handler));
    if (url == nil || url.host.length == 0) {
      [http().session.delegateQueue addOperationWithBlock:^{ shared->onEnd(HttpError::kInvalidUrl); }];
      return std::make_shared<NoTransfer>();
    }
    NSMutableURLRequest *message = [NSMutableURLRequest requestWithURL:url];
    message.HTTPMethod = textOf(request.method);
    message.timeoutInterval = request.timeoutSeconds;
    for (const auto &[name, value] : request.headers) [message setValue:textOf(value) forHTTPHeaderField:textOf(name)];
    if (!request.body.empty()) message.HTTPBody = [NSData dataWithBytes:request.body.data() length:request.body.size()];
    return std::make_shared<SessionTransfer>([http() start:message handler:std::move(shared)]);
  }
}

}  // namespace pixelplayer
