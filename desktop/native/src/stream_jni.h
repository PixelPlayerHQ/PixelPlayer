#pragma once

#include <cstdint>
#include <memory>

namespace pixelplayer {

class RemoteFile;

/** The file that NativeStream.open() gave [stream] for. Null for 0 and once it was closed. */
std::shared_ptr<RemoteFile> remoteFile(int64_t stream);

}  // namespace pixelplayer
