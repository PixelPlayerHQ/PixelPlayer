#include <windows.h>

#include <dxgi1_4.h>
#include <psapi.h>
#include <tlhelp32.h>
#include <wrl/client.h>

#include <cmath>
#include <cstring>
#include <string>
#include <thread>
#include <vector>

#include "trial.h"

// The window gets the messages of a wheel. The pointer is the real one: without it Windows says at
// once that it has left the window.

namespace {

using Microsoft::WRL::ComPtr;

std::vector<ComPtr<IDXGIAdapter3>> adapters;

/** The window of the app, which is the largest one. */
HWND window() {
  struct Largest {
    HWND window = nullptr;
    LONG area = 0;
  } largest;
  EnumWindows([](HWND window, LPARAM data) -> BOOL {
    auto& largest = *reinterpret_cast<Largest*>(data);
    DWORD process = 0;
    GetWindowThreadProcessId(window, &process);
    WINDOWPLACEMENT place = {sizeof place};
    if (process != GetCurrentProcessId() || GetWindow(window, GW_OWNER) || !GetWindowPlacement(window, &place)) return TRUE;
    const RECT& normal = place.rcNormalPosition;
    const LONG area = (normal.right - normal.left) * (normal.bottom - normal.top);
    if ((IsWindowVisible(window) || IsIconic(window)) && area > largest.area) largest = {window, area};
    return TRUE;
  }, reinterpret_cast<LPARAM>(&largest));
  return largest.window;
}

/** On the screen, at these fractions of the window, or so many points above its lower edge if [y] is negative. */
POINT place(HWND window, double x, double y) {
  RECT inside;
  GetClientRect(window, &inside);
  const double scale = GetDpiForWindow(window) / 96.0;
  POINT point = {std::lround(x * inside.right), std::lround(y < 0 ? inside.bottom + y * scale : y * inside.bottom)};
  ClientToScreen(window, &point);
  return point;
}

int64_t microsOf(const FILETIME& time) { return static_cast<int64_t>(ULARGE_INTEGER{{time.dwLowDateTime, time.dwHighDateTime}}.QuadPart / 10); }

/** Shows a frame through ANGLE. Its first bytes are ours, and its own again while it runs. */
using Swap = unsigned(__stdcall*)(void*, void*);
Swap swapBuffers;
BYTE own[12], theirs[12];

unsigned __stdcall countedSwap(void* display, void* surface) {
  memcpy(reinterpret_cast<void*>(swapBuffers), theirs, sizeof theirs);
  FlushInstructionCache(GetCurrentProcess(), reinterpret_cast<void*>(swapBuffers), sizeof theirs);
  const unsigned result = swapBuffers(display, surface);
  memcpy(reinterpret_cast<void*>(swapBuffers), own, sizeof own);
  FlushInstructionCache(GetCurrentProcess(), reinterpret_cast<void*>(swapBuffers), sizeof own);
  trial::write("F %.5f\n", trial::now());
  return result;
}

/** Only one thread of the app shows frames, so nobody else runs through these bytes meanwhile. */
void watchFrames() {
  const HMODULE egl = GetModuleHandleW(L"libEGL.dll");
  swapBuffers = egl ? reinterpret_cast<Swap>(reinterpret_cast<void*>(GetProcAddress(egl, "eglSwapBuffers"))) : nullptr;
  DWORD before;
  if (!swapBuffers || !VirtualProtect(reinterpret_cast<void*>(swapBuffers), sizeof own, PAGE_EXECUTE_READWRITE, &before)) return;
  // mov rax, countedSwap; jmp rax
  const auto target = reinterpret_cast<uint64_t>(countedSwap);
  own[0] = 0x48;
  own[1] = 0xb8;
  memcpy(own + 2, &target, sizeof target);
  own[10] = 0xff;
  own[11] = 0xe0;
  memcpy(theirs, reinterpret_cast<void*>(swapBuffers), sizeof theirs);
  memcpy(reinterpret_cast<void*>(swapBuffers), own, sizeof own);
  FlushInstructionCache(GetCurrentProcess(), reinterpret_cast<void*>(swapBuffers), sizeof own);
}

}  // namespace

namespace trial {

double now() {
  LARGE_INTEGER count, perSecond;
  QueryPerformanceCounter(&count);
  QueryPerformanceFrequency(&perSecond);
  return static_cast<double>(count.QuadPart) / static_cast<double>(perSecond.QuadPart);
}

void prepare() {
  ComPtr<IDXGIFactory1> factory;
  if (SUCCEEDED(CreateDXGIFactory1(IID_PPV_ARGS(&factory)))) {
    ComPtr<IDXGIAdapter1> adapter;
    for (UINT i = 0; factory->EnumAdapters1(i, adapter.ReleaseAndGetAddressOf()) == S_OK; i++) {
      ComPtr<IDXGIAdapter3> newer;
      if (SUCCEEDED(adapter.As(&newer))) adapters.push_back(std::move(newer));
    }
  }
  watchFrames();
}

Sample sample() {
  Sample result;
  PROCESS_MEMORY_COUNTERS_EX2 memory = {};
  memory.cb = sizeof memory;
  GetProcessMemoryInfo(GetCurrentProcess(), reinterpret_cast<PROCESS_MEMORY_COUNTERS*>(&memory), sizeof memory);
  // What the Task Manager shows, and what the process was promised.
  result.footprint = memory.PrivateWorkingSetSize;
  result.dirty = memory.PrivateUsage;
  for (const auto& adapter : adapters) {
    for (const auto group : {DXGI_MEMORY_SEGMENT_GROUP_LOCAL, DXGI_MEMORY_SEGMENT_GROUP_NON_LOCAL}) {
      DXGI_QUERY_VIDEO_MEMORY_INFO video = {};
      if (SUCCEEDED(adapter->QueryVideoMemoryInfo(0, group, &video))) result.graphics += video.CurrentUsage;
    }
  }
  HEAP_SUMMARY heap = {};
  heap.cb = sizeof heap;
  if (HeapSummary(GetProcessHeap(), 0, &heap)) result.heap = heap.cbAllocated;
  FILETIME created, ended, system, user, ownSystem, ownUser;
  GetProcessTimes(GetCurrentProcess(), &created, &ended, &system, &user);
  GetThreadTimes(GetCurrentThread(), &created, &ended, &ownSystem, &ownUser);
  result.cpuMicros = microsOf(system) + microsOf(user) - microsOf(ownSystem) - microsOf(ownUser);
  return result;
}

void writeThreads() {
  const HANDLE list = CreateToolhelp32Snapshot(TH32CS_SNAPTHREAD, 0);
  const HWND shown = window();
  const DWORD main = shown ? GetWindowThreadProcessId(shown, nullptr) : 0;
  THREADENTRY32 entry = {};
  entry.dwSize = sizeof entry;
  for (BOOL isOne = Thread32First(list, &entry); isOne; isOne = Thread32Next(list, &entry)) {
    if (entry.th32OwnerProcessID != GetCurrentProcessId()) continue;
    const HANDLE thread = OpenThread(THREAD_QUERY_LIMITED_INFORMATION, FALSE, entry.th32ThreadID);
    if (!thread) continue;
    char name[64] = "";
    PWSTR text = nullptr;
    if (SUCCEEDED(GetThreadDescription(thread, &text)) && text) {
      WideCharToMultiByte(CP_UTF8, 0, text, -1, name, sizeof name - 1, nullptr, nullptr);
      LocalFree(text);
    }
    FILETIME created, ended, system, user;
    if (GetThreadTimes(thread, &created, &ended, &system, &user)) {
      writeThread(entry.th32ThreadID == main ? "main" : name, entry.th32ThreadID, microsOf(system) + microsOf(user));
    }
    CloseHandle(thread);
  }
  CloseHandle(list);
}

}  // namespace trial

/** A wheel that turns at [speed] points a second for so long, over the middle of the window. */
TRIAL(void, scroll)(JNIEnv*, jclass, jdouble speed, jdouble seconds) {
  std::thread([speed, seconds] {
    const HWND target = window();
    if (!target) return;
    const POINT at = place(target, 0.5, 0.5);
    const HANDLE timer = CreateWaitableTimerExW(nullptr, nullptr, CREATE_WAITABLE_TIMER_HIGH_RESOLUTION, TIMER_ALL_ACCESS);
    LARGE_INTEGER due;
    due.QuadPart = -1;
    SetWaitableTimer(timer, &due, 8, nullptr, nullptr, FALSE);
    const double startedAt = trial::now();
    int turned = 0;
    for (double elapsed = 0; elapsed < seconds; elapsed = trial::now() - startedAt) {
      const auto angle = static_cast<int>(-elapsed * speed / trial::kPointsPerLine * WHEEL_DELTA);
      if (angle != turned) PostMessageW(target, WM_MOUSEWHEEL, MAKEWPARAM(0, angle - turned), MAKELPARAM(at.x, at.y));
      turned = angle;
      WaitForSingleObject(timer, 100);
    }
    CloseHandle(timer);
  }).detach();
}

/** The pointer goes to these fractions of the window, or so many points above its lower edge if [y] is negative. */
TRIAL(void, move)(JNIEnv*, jclass, jdouble x, jdouble y) {
  const HWND target = window();
  if (!target) return;
  const POINT at = place(target, x, y);
  SetCursorPos(at.x, at.y);
}

TRIAL(void, hide)(JNIEnv*, jclass, jboolean isHidden) {
  if (const HWND target = window()) ShowWindowAsync(target, isHidden ? SW_MINIMIZE : SW_RESTORE);
}

TRIAL(void, resize)(JNIEnv*, jclass, jdouble width, jdouble height) {
  const HWND target = window();
  if (!target) return;
  const double scale = GetDpiForWindow(target) / 96.0;
  SetWindowPos(target, nullptr, 0, 0, static_cast<int>(std::lround(width * scale)), static_cast<int>(std::lround(height * scale)),
               SWP_NOMOVE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_ASYNCWINDOWPOS);
}
