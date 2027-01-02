#include "stream_jni.h"

#include "http.h"
#include "jni_util.h"
#include "remote_file.h"

namespace pixelplayer {

namespace {

Registry<RemoteFile> streams;

jbyteArray stateToJava(JNIEnv* env, const RemoteFile::State& state) {
  Writer writer;
  writer.put<int32_t>(state.status).put(state.loaded).put(state.size).put<int32_t>(state.failure);
  writer.put(static_cast<int32_t>(state.error)).put<int32_t>(state.httpStatus).put(state.answer);
  return toJava(env, writer.data());
}

}  // namespace

std::shared_ptr<RemoteFile> remoteFile(int64_t stream) { return streams.find(stream); }

}  // namespace pixelplayer

using namespace pixelplayer;

#define STREAM(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_engine_NativeStream_##name

extern "C" {

STREAM(jlong, open)(JNIEnv* env, jclass, jbyteArray path, jbyteArray method, jbyteArray url, jbyteArray headers, jbyteArray body, jlong durationMs,
                    jlong maxUnknownBytes, jlong reservedBytes, jlong patienceMs) {
  HttpRequest request;
  request.method = fromJava(env, method);
  request.url = fromJava(env, url);
  request.headers = httpHeaders(fromJava(env, headers));
  if (body) request.body = fromJava(env, body);
  return streams.add(std::make_shared<RemoteFile>(fromJava(env, path), std::move(request), durationMs,
                                                  RemoteFile::Limits{maxUnknownBytes, reservedBytes, patienceMs * 1'000'000}));
}

STREAM(void, load)(JNIEnv*, jclass, jlong id, jboolean isWanted) {
  const auto file = streams.find(id);
  if (!file) return;
  if (isWanted) {
    file->load();
  } else {
    file->unload();
  }
}

STREAM(void, suspend)(JNIEnv*, jclass, jlong id, jboolean isSuspended) {
  if (const auto file = streams.find(id)) file->suspend(isSuspended);
}

/** Null once the stream is closed. */
STREAM(jbyteArray, await)(JNIEnv* env, jclass, jlong id, jlong loaded, jlong step, jlong ms) {
  const auto file = streams.find(id);
  return file ? stateToJava(env, file->wait(loaded, step, ms)) : nullptr;
}

/** A song that plays goes on loading as long as the engine needs it. */
STREAM(void, close)(JNIEnv*, jclass, jlong id) {
  if (const auto file = streams.remove(id)) file->unload();
}

}  // extern "C"
