#include <CoreAudio/CoreAudio.h>
#include <dispatch/dispatch.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <thread>
#include <vector>

#include "output.h"

using namespace pixelplayer;

namespace {

/**
 * Stands in for the functions of CoreAudio that output.cpp links to. Every listener hears of a
 * change as soon as it is there, and of another one while it goes and shortly after that.
 */
struct FakeHal {
  struct Listener {
    AudioObjectID object;
    AudioObjectPropertySelector selector;
  };
  static constexpr AudioObjectID kDevices[] = {70, 71};

  std::mutex mutex;
  std::vector<Listener> listeners;

  static void call(dispatch_queue_t queue, AudioObjectPropertyListenerBlock block, int afterMs) {
    dispatch_after(dispatch_time(DISPATCH_TIME_NOW, afterMs * 1'000'000LL), queue, ^{
      const AudioObjectPropertyAddress address = {kAudioHardwarePropertyDevices, kAudioObjectPropertyScopeGlobal, kAudioObjectPropertyElementMain};
      block(1, &address);
    });
  }
} hal;

}  // namespace

bool letsGoOfDevices() {
  std::atomic<int> changes{0};
  for (int i = 0; i < 200; i++) {
    const auto output = makeSystemOutput();
    output->onChange([&] { changes++; });
    if (i % 2) std::this_thread::sleep_for(std::chrono::microseconds(200));
    output->onChange(nullptr);
    const int before = changes;
    std::this_thread::sleep_for(std::chrono::milliseconds(3));
    if (changes != before) {
      fprintf(stderr, "a change was reported after the end\n");
      return false;
    }
  }
  const std::lock_guard<std::mutex> lock(hal.mutex);
  if (!hal.listeners.empty()) fprintf(stderr, "%zu listeners were left behind\n", hal.listeners.size());
  return hal.listeners.empty() && changes > 0;
}

OSStatus AudioObjectAddPropertyListenerBlock(AudioObjectID object, const AudioObjectPropertyAddress* address, dispatch_queue_t queue,
                                             AudioObjectPropertyListenerBlock block) {
  const std::lock_guard<std::mutex> lock(hal.mutex);
  hal.listeners.push_back({object, address->mSelector});
  FakeHal::call(queue, block, 0);
  return noErr;
}

OSStatus AudioObjectRemovePropertyListenerBlock(AudioObjectID object, const AudioObjectPropertyAddress* address, dispatch_queue_t queue,
                                                AudioObjectPropertyListenerBlock block) {
  const std::lock_guard<std::mutex> lock(hal.mutex);
  const auto listener = std::find_if(hal.listeners.begin(), hal.listeners.end(), [&](const FakeHal::Listener& other) {
    return other.object == object && other.selector == address->mSelector;
  });
  if (listener == hal.listeners.end()) return kAudioHardwareIllegalOperationError;
  hal.listeners.erase(listener);
  FakeHal::call(queue, block, 0);
  FakeHal::call(queue, block, 1);
  return noErr;
}

OSStatus AudioObjectGetPropertyDataSize(AudioObjectID, const AudioObjectPropertyAddress* address, UInt32, const void*, UInt32* size) {
  *size = address->mSelector == kAudioHardwarePropertyDevices ? sizeof FakeHal::kDevices : sizeof(AudioObjectID);
  return noErr;
}

OSStatus AudioObjectGetPropertyData(AudioObjectID, const AudioObjectPropertyAddress* address, UInt32, const void*, UInt32* size, void* data) {
  if (address->mSelector == kAudioDevicePropertyIsHidden) return kAudioHardwareUnknownPropertyError;
  if (address->mSelector == kAudioHardwarePropertyDevices) {
    memcpy(data, FakeHal::kDevices, *size);
  } else {
    memset(data, 0, *size);
  }
  return noErr;
}
