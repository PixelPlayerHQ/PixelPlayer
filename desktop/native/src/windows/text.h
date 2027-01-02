#pragma once

#include <windows.h>

#include <string>

// Windows takes UTF-16. Everything else here is UTF-8.

namespace pixelplayer {

std::wstring wide(const std::string& text);
std::string narrow(const wchar_t* text, size_t length);
inline std::string narrow(const std::wstring& text) { return narrow(text.data(), text.size()); }

/** [path] for functions of Windows, also if it is longer than 260 characters. */
std::wstring widePath(const std::string& path);

}  // namespace pixelplayer
