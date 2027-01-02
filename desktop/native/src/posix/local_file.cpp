#include <fcntl.h>
#include <sys/stat.h>
#include <sys/statvfs.h>
#include <unistd.h>

#include <cerrno>

#include "platform.h"

namespace pixelplayer {

LocalFile::~LocalFile() {
  if (isOpen()) ::close(static_cast<int>(handle_));
}

int LocalFile::open(const std::string& path) {
  handle_ = ::open(path.c_str(), O_RDONLY | O_CLOEXEC);
  return isOpen() ? 0 : errno;
}

int LocalFile::create(const std::string& path) {
  handle_ = ::open(path.c_str(), O_RDWR | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
  return isOpen() ? 0 : errno;
}

int64_t LocalFile::read(void* buffer, size_t size, int64_t position) const {
  return pread(static_cast<int>(handle_), buffer, size, position);
}

bool LocalFile::write(const char* data, size_t size, int64_t position) {
  while (size > 0) {
    const ssize_t written = pwrite(static_cast<int>(handle_), data, size, position);
    if (written < 0) {
      if (errno == EINTR) continue;
      return false;
    }
    data += written;
    size -= static_cast<size_t>(written);
    position += written;
  }
  return true;
}

int64_t LocalFile::size() const {
  struct stat file;
  return fstat(static_cast<int>(handle_), &file) == 0 ? int64_t{file.st_size} : -1;
}

int64_t LocalFile::freeBytes() const {
  struct statvfs disk;
  if (fstatvfs(static_cast<int>(handle_), &disk) != 0) return -1;
  return static_cast<int64_t>(disk.f_bavail) * static_cast<int64_t>(disk.f_frsize);
}

}  // namespace pixelplayer
