#include <windows.h>

#include <jni.h>
#include <shobjidl.h>
#include <wrl/client.h>

#include <string>
#include <thread>

#include "jni_util.h"
#include "text.h"
#include "time_text.h"

// The few things the app asks Windows for that Nucleus has no function for.

#define SYSTEM(type, name) JNIEXPORT type JNICALL Java_com_pixel_player_desktop_SystemBridge_##name

namespace {

using namespace pixelplayer;
using Microsoft::WRL::ComPtr;

enum class Dialog { kFolder, kOpenPlaylist, kSavePlaylist };

jbyteArray bytes(JNIEnv* env, const std::string& text) { return toJava(env, {text.begin(), text.end()}); }

/** The window of this app that the user looks at. The dialog lies over it and has to be answered first. */
HWND ownWindow() {
  const HWND window = GetForegroundWindow();
  DWORD process = 0;
  GetWindowThreadProcessId(window, &process);
  return process == GetCurrentProcessId() ? window : nullptr;
}

/** On a thread that only the dialog uses, in the way that it wants COM. Empty when it was cancelled. */
std::wstring choose(Dialog kind, const std::wstring& title, const std::wstring& name) {
  ComPtr<IFileDialog> dialog;
  const CLSID& type = kind == Dialog::kSavePlaylist ? __uuidof(FileSaveDialog) : __uuidof(FileOpenDialog);
  if (FAILED(CoCreateInstance(type, nullptr, CLSCTX_INPROC_SERVER, IID_PPV_ARGS(&dialog)))) return {};
  FILEOPENDIALOGOPTIONS options = 0;
  dialog->GetOptions(&options);
  dialog->SetOptions(options | FOS_FORCEFILESYSTEM | FOS_NOCHANGEDIR | (kind == Dialog::kFolder ? FOS_PICKFOLDERS : 0));
  if (!title.empty()) dialog->SetTitle(title.c_str());
  if (!name.empty()) dialog->SetFileName(name.c_str());
  if (kind == Dialog::kOpenPlaylist) {
    const COMDLG_FILTERSPEC filter = {L"M3U", L"*.m3u8;*.m3u"};
    dialog->SetFileTypes(1, &filter);
  } else if (kind == Dialog::kSavePlaylist) {
    const COMDLG_FILTERSPEC filter = {L"M3U8", L"*.m3u8"};
    dialog->SetFileTypes(1, &filter);
    dialog->SetDefaultExtension(L"m3u8");
  }
  ComPtr<IShellItem> item;
  LPWSTR path = nullptr;
  if (FAILED(dialog->Show(ownWindow())) || FAILED(dialog->GetResult(&item)) || FAILED(item->GetDisplayName(SIGDN_FILESYSPATH, &path))) return {};
  std::wstring result = path;
  CoTaskMemFree(path);
  return result;
}

jbyteArray pathFrom(JNIEnv* env, Dialog kind, const std::string& title, const std::string& name = {}) {
  std::wstring path;
  std::thread([&] {
    if (FAILED(CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED | COINIT_DISABLE_OLE1DDE))) return;
    path = choose(kind, wide(title), wide(name));
    CoUninitialize();
  }).join();
  return path.empty() ? nullptr : bytes(env, narrow(path));
}

bool has24Hours() {
  wchar_t format[80] = L"";
  GetLocaleInfoEx(LOCALE_NAME_USER_DEFAULT, LOCALE_SSHORTTIME, format, ARRAYSIZE(format));
  return wcschr(format, L'H') != nullptr;
}

}  // namespace

extern "C" {

/** "Animation effects" in the settings of accessibility, switched off. */
SYSTEM(jboolean, isMotionReduced)(JNIEnv*, jclass) {
  BOOL isAnimated = TRUE;
  SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION, 0, &isAnimated, 0);
  return !isAnimated;
}

/** The languages that Windows shows itself in, the first one first, one in each line. */
SYSTEM(jbyteArray, languages)(JNIEnv* env, jclass) {
  ULONG count = 0, size = 0;
  GetUserPreferredUILanguages(MUI_LANGUAGE_NAME, &count, nullptr, &size);
  std::wstring list(size, L'\0');
  if (!GetUserPreferredUILanguages(MUI_LANGUAGE_NAME, &count, list.data(), &size)) return bytes(env, "en");
  // Each has a zero behind it, and the list another one.
  list.resize(list.find(std::wstring(2, L'\0')));
  for (wchar_t& c : list) c = c ? c : L'\n';
  return bytes(env, narrow(list));
}

/** The time of day at [ms] since 1970 in [language], with 12 or 24 hours as the system shows it. */
SYSTEM(jbyteArray, timeOfDay)(JNIEnv* env, jclass, jlong ms, jbyteArray language) {
  constexpr int64_t kFrom1601To1970Ms = 11'644'473'600'000;
  ULARGE_INTEGER time;
  time.QuadPart = static_cast<ULONGLONG>(ms + kFrom1601To1970Ms) * 10'000;
  const FILETIME file = {time.LowPart, time.HighPart};
  SYSTEMTIME everywhere, local;
  FileTimeToSystemTime(&file, &everywhere);
  SystemTimeToTzSpecificLocalTimeEx(nullptr, &everywhere, &local);
  return bytes(env, timeText(local.wHour, local.wMinute, has24Hours(), fromJava(env, language)));
}

/** The system's dialog for one folder, called [message]. Null when it was cancelled. */
SYSTEM(jbyteArray, chooseFolder)(JNIEnv* env, jclass, jbyteArray message) { return pathFrom(env, Dialog::kFolder, fromJava(env, message)); }

/** The same for one M3U file. */
SYSTEM(jbyteArray, choosePlaylist)(JNIEnv* env, jclass, jbyteArray message) {
  return pathFrom(env, Dialog::kOpenPlaylist, fromJava(env, message));
}

/** The same for where to save one that is called [name] at first. The dialog asks before it replaces a file. */
SYSTEM(jbyteArray, choosePlaylistTarget)(JNIEnv* env, jclass, jbyteArray name) {
  return pathFrom(env, Dialog::kSavePlaylist, {}, fromJava(env, name));
}

/** What is taken from the heap of the process now: most of it are the pictures of Skia. */
JNIEXPORT jlong JNICALL Java_com_pixel_player_desktop_Graphics_heapBytes(JNIEnv*, jclass) {
  HEAP_SUMMARY heap = {};
  heap.cb = sizeof heap;
  HeapSummary(GetProcessHeap(), 0, &heap);
  return static_cast<jlong>(heap.cbAllocated);
}

}  // extern "C"
