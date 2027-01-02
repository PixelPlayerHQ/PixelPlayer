#include "text.h"

namespace pixelplayer {

std::wstring wide(const std::string& text) {
  const auto size = static_cast<int>(text.size());
  std::wstring result(static_cast<size_t>(MultiByteToWideChar(CP_UTF8, 0, text.data(), size, nullptr, 0)), L'\0');
  MultiByteToWideChar(CP_UTF8, 0, text.data(), size, result.data(), static_cast<int>(result.size()));
  return result;
}

std::string narrow(const wchar_t* text, size_t length) {
  const auto size = static_cast<int>(length);
  std::string result(static_cast<size_t>(WideCharToMultiByte(CP_UTF8, 0, text, size, nullptr, 0, nullptr, nullptr)), '\0');
  WideCharToMultiByte(CP_UTF8, 0, text, size, result.data(), static_cast<int>(result.size()), nullptr, nullptr);
  return result;
}

std::wstring widePath(const std::string& path) {
  std::wstring name = wide(path);
  // Folders may only have 248, and a relative path gets the one of the process before it.
  if (name.compare(0, 4, L"\\\\?\\") == 0) return name;
  std::wstring full(name.size() + MAX_PATH, L'\0');
  DWORD length = GetFullPathNameW(name.c_str(), static_cast<DWORD>(full.size()), full.data(), nullptr);
  if (length >= full.size()) {
    full.resize(length);
    length = GetFullPathNameW(name.c_str(), static_cast<DWORD>(full.size()), full.data(), nullptr);
  }
  full.resize(length);
  if (length < 248) return name;
  // What begins like this is taken as it is, so it has to be complete and with backslashes, as it is now.
  return full.compare(0, 2, L"\\\\") == 0 ? L"\\\\?\\UNC" + full.substr(1) : L"\\\\?\\" + full;
}

}  // namespace pixelplayer
