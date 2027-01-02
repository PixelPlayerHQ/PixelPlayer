#include "platform.h"

#include <windows.h>

#include <realtimeapiset.h>
#include <winioctl.h>

#include <cerrno>
#include <memory>
#include <utility>

#include "text.h"

namespace pixelplayer {

namespace {

HANDLE handleOf(intptr_t handle) { return reinterpret_cast<HANDLE>(handle); }

int errorNumber() {
  switch (GetLastError()) {
    case ERROR_FILE_NOT_FOUND:
    case ERROR_PATH_NOT_FOUND:
    case ERROR_INVALID_NAME: return ENOENT;
    case ERROR_ACCESS_DENIED:
    case ERROR_SHARING_VIOLATION: return EACCES;
    case ERROR_DISK_FULL: return ENOSPC;
    default: return EIO;
  }
}

intptr_t openFile(const std::string& path, DWORD access, DWORD disposition) {
  return reinterpret_cast<intptr_t>(CreateFileW(widePath(path).c_str(), access, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, nullptr,
                                                disposition, FILE_ATTRIBUTE_NORMAL, nullptr));
}

OVERLAPPED placeOf(int64_t position) {
  OVERLAPPED place = {};
  place.Offset = static_cast<DWORD>(position);
  place.OffsetHigh = static_cast<DWORD>(position >> 32);
  return place;
}

}  // namespace

int64_t nowNs() {
  ULONGLONG time;
  QueryUnbiasedInterruptTimePrecise(&time);
  return static_cast<int64_t>(time) * 100;
}

void prepareThread(const char* name) { SetThreadDescription(GetCurrentThread(), wide(name).c_str()); }

void runLater(int64_t ms, std::function<void()> action) {
  auto owned = std::make_unique<std::function<void()>>(std::move(action));
  const auto run = [](PTP_CALLBACK_INSTANCE, void* context, PTP_TIMER timer) {
    (*std::unique_ptr<std::function<void()>>(static_cast<std::function<void()>*>(context)))();
    CloseThreadpoolTimer(timer);
  };
  const PTP_TIMER timer = CreateThreadpoolTimer(run, owned.get(), nullptr);
  if (!timer) return;
  owned.release();
  // Negative: from now on.
  ULARGE_INTEGER due;
  due.QuadPart = static_cast<ULONGLONG>(-ms * 10'000);
  FILETIME time = {due.LowPart, due.HighPart};
  SetThreadpoolTimer(timer, &time, 0, 0);
}

Semaphore::Semaphore() : semaphore_(CreateSemaphoreW(nullptr, 0, 1, nullptr)) {}
Semaphore::~Semaphore() { CloseHandle(semaphore_); }
void Semaphore::post() { ReleaseSemaphore(semaphore_, 1, nullptr); }
void Semaphore::waitForPost(int64_t ms) { WaitForSingleObject(semaphore_, ms < 0 ? INFINITE : static_cast<DWORD>(ms)); }

LocalFile::~LocalFile() {
  if (isOpen()) CloseHandle(handleOf(handle_));
}

int LocalFile::open(const std::string& path) {
  handle_ = openFile(path, GENERIC_READ, OPEN_EXISTING);
  return isOpen() ? 0 : errorNumber();
}

int LocalFile::create(const std::string& path) {
  handle_ = openFile(path, GENERIC_READ | GENERIC_WRITE, CREATE_ALWAYS);
  if (!isOpen()) return errorNumber();
  // A jump leaves a gap, which NTFS would otherwise fill with zeros before it goes on.
  DWORD size;
  DeviceIoControl(handleOf(handle_), FSCTL_SET_SPARSE, nullptr, 0, nullptr, 0, &size, nullptr);
  return 0;
}

int64_t LocalFile::read(void* buffer, size_t size, int64_t position) const {
  OVERLAPPED place = placeOf(position);
  DWORD count = 0;
  if (ReadFile(handleOf(handle_), buffer, static_cast<DWORD>(size), &count, &place)) return count;
  return GetLastError() == ERROR_HANDLE_EOF ? 0 : -1;
}

bool LocalFile::write(const char* data, size_t size, int64_t position) {
  while (size > 0) {
    OVERLAPPED place = placeOf(position);
    DWORD written = 0;
    if (!WriteFile(handleOf(handle_), data, static_cast<DWORD>(size), &written, &place)) return false;
    data += written;
    size -= written;
    position += written;
  }
  return true;
}

int64_t LocalFile::size() const {
  LARGE_INTEGER size;
  return GetFileSizeEx(handleOf(handle_), &size) ? size.QuadPart : -1;
}

int64_t LocalFile::freeBytes() const {
  std::wstring path(GetFinalPathNameByHandleW(handleOf(handle_), nullptr, 0, VOLUME_NAME_DOS), L'\0');
  path.resize(GetFinalPathNameByHandleW(handleOf(handle_), path.data(), static_cast<DWORD>(path.size()), VOLUME_NAME_DOS));
  path.resize(path.rfind(L'\\') + 1);
  ULARGE_INTEGER free;
  return GetDiskFreeSpaceExW(path.c_str(), &free, nullptr, nullptr) ? static_cast<int64_t>(free.QuadPart) : -1;
}

}  // namespace pixelplayer
