#include <AudioToolbox/AudioToolbox.h>
#include <CoreAudio/CoreAudio.h>
#include <dispatch/dispatch.h>

#include <algorithm>
#include <cstring>
#include <memory>

#include "miniaudio_output.h"

namespace pixelplayer {

namespace {

constexpr AudioObjectPropertyAddress globalProperty(AudioObjectPropertySelector selector) {
  return {selector, kAudioObjectPropertyScopeGlobal, kAudioObjectPropertyElementMain};
}

constexpr AudioObjectPropertyAddress outputProperty(AudioObjectPropertySelector selector) {
  return {selector, kAudioObjectPropertyScopeOutput, kAudioObjectPropertyElementMain};
}

template <typename T>
T read(AudioObjectID object, AudioObjectPropertyAddress address, T fallback) {
  T value = fallback;
  UInt32 size = sizeof value;
  return AudioObjectGetPropertyData(object, &address, 0, nullptr, &size, &value) == noErr ? value : fallback;
}

template <typename T>
std::vector<T> readList(AudioObjectID object, AudioObjectPropertyAddress address) {
  UInt32 size = 0;
  if (AudioObjectGetPropertyDataSize(object, &address, 0, nullptr, &size) != noErr) return {};
  std::vector<T> list(size / sizeof(T));
  if (AudioObjectGetPropertyData(object, &address, 0, nullptr, &size, list.data()) != noErr) return {};
  list.resize(size / sizeof(T));
  return list;
}

std::string readText(AudioObjectID object, AudioObjectPropertySelector selector) {
  const auto text = read<CFStringRef>(object, globalProperty(selector), nullptr);
  if (!text) return {};
  std::string result(static_cast<size_t>(CFStringGetMaximumSizeForEncoding(CFStringGetLength(text), kCFStringEncodingUTF8)) + 1, '\0');
  CFStringGetCString(text, result.data(), static_cast<CFIndex>(result.size()), kCFStringEncodingUTF8);
  CFRelease(text);
  result.resize(strlen(result.c_str()));
  return result;
}

std::vector<AudioObjectID> outputObjects() {
  std::vector<AudioObjectID> outputs;
  for (const AudioObjectID object : readList<AudioObjectID>(kAudioObjectSystemObject, globalProperty(kAudioHardwarePropertyDevices))) {
    if (readList<AudioObjectID>(object, outputProperty(kAudioDevicePropertyStreams)).empty()) continue;
    if (read<UInt32>(object, outputProperty(kAudioDevicePropertyIsHidden), 0)) continue;
    outputs.push_back(object);
  }
  return outputs;
}

/**
 * Calls back when the devices, the default one, or the sample rate or life of one of them change.
 * CoreAudio may still call once more after a listener is removed, so its block owns what it uses.
 */
class DeviceWatcher {
 public:
  explicit DeviceWatcher(std::function<void()> onChange)
      : queue_(dispatch_queue_create("com.pixel.player.desktop.devices", DISPATCH_QUEUE_SERIAL)),
        listeners_(std::make_shared<Listeners>(queue_, std::move(onChange))) {
    const std::shared_ptr<Listeners> listeners = listeners_;
    block_ = Block_copy(^(UInt32, const AudioObjectPropertyAddress*) { listeners->handleChange(); });
    dispatch_sync(queue_, ^{ listeners->start(block_); });
  }

  ~DeviceWatcher() {
    dispatch_sync(queue_, ^{ listeners_->stop(); });
    Block_release(block_);
    dispatch_release(queue_);
  }

 private:
  /** Only used on the queue. */
  class Listeners {
   public:
    Listeners(dispatch_queue_t queue, std::function<void()> onChange) : queue_(queue), onChange_(std::move(onChange)) {}

    void start(AudioObjectPropertyListenerBlock block) {
      block_ = block;
      add(kAudioObjectSystemObject, kAudioHardwarePropertyDevices);
      add(kAudioObjectSystemObject, kAudioHardwarePropertyDefaultOutputDevice);
      watchDevices();
    }

    void stop() {
      for (const Watched& watched : watched_) remove(watched);
      watched_.clear();
      block_ = nullptr;
    }

    void handleChange() {
      if (!block_) return;
      watchDevices();
      onChange_();
    }

   private:
    struct Watched {
      AudioObjectID object;
      AudioObjectPropertySelector selector;
    };

    void watchDevices() {
      const std::vector<AudioObjectID> objects = outputObjects();
      std::vector<Watched> kept;
      for (const Watched& watched : watched_) {
        if (watched.object == kAudioObjectSystemObject || std::find(objects.begin(), objects.end(), watched.object) != objects.end()) {
          kept.push_back(watched);
        } else {
          remove(watched);
        }
      }
      watched_ = std::move(kept);
      for (const AudioObjectID object : objects) {
        const bool isKnown = std::any_of(watched_.begin(), watched_.end(), [object](const Watched& w) { return w.object == object; });
        if (!isKnown) add(object, kAudioDevicePropertyNominalSampleRate);
      }
    }

    void add(AudioObjectID object, AudioObjectPropertySelector selector) {
      const AudioObjectPropertyAddress address = globalProperty(selector);
      if (AudioObjectAddPropertyListenerBlock(object, &address, queue_, block_) == noErr) watched_.push_back({object, selector});
    }

    void remove(const Watched& watched) {
      const AudioObjectPropertyAddress address = globalProperty(watched.selector);
      AudioObjectRemovePropertyListenerBlock(watched.object, &address, queue_, block_);
    }

    const dispatch_queue_t queue_;
    const std::function<void()> onChange_;
    /** Null before start() and after stop(). */
    AudioObjectPropertyListenerBlock block_ = nullptr;
    std::vector<Watched> watched_;
  };

  const dispatch_queue_t queue_;
  const std::shared_ptr<Listeners> listeners_;
  AudioObjectPropertyListenerBlock block_;
};

class SystemOutput final : public MiniaudioOutput {
 public:
  SystemOutput() : MiniaudioOutput(ma_backend_coreaudio) {}

  std::vector<Device> devices() override {
    const auto standard = read<AudioObjectID>(kAudioObjectSystemObject, globalProperty(kAudioHardwarePropertyDefaultOutputDevice), 0);
    std::vector<Device> devices;
    for (const AudioObjectID object : outputObjects()) {
      Device device;
      device.id = readText(object, kAudioDevicePropertyDeviceUID);
      device.name = readText(object, kAudioObjectPropertyName);
      device.isDefault = object == standard;
      device.sampleRate = static_cast<int>(read<Float64>(object, globalProperty(kAudioDevicePropertyNominalSampleRate), 48'000));
      if (!device.id.empty()) devices.push_back(std::move(device));
    }
    return devices;
  }

  void onChange(std::function<void()> onChange) override {
    watcher_.reset();
    if (onChange) watcher_ = std::make_unique<DeviceWatcher>(std::move(onChange));
  }

  int latencyFrames() const override {
    const AudioObjectID object = device().coreaudio.deviceObjectIDPlayback;
    UInt32 latency = read<UInt32>(object, outputProperty(kAudioDevicePropertyLatency), 0) +
                     read<UInt32>(object, outputProperty(kAudioDevicePropertySafetyOffset), 0) +
                     read<UInt32>(object, outputProperty(kAudioDevicePropertyBufferFrameSize), 0);
    const auto streams = readList<AudioObjectID>(object, outputProperty(kAudioDevicePropertyStreams));
    if (!streams.empty()) latency += read<UInt32>(streams[0], globalProperty(kAudioStreamPropertyLatency), 0);
    return static_cast<int>(latency);
  }

 protected:
  bool nameDevice(const Device& device, ma_device_id& id) const override {
    strlcpy(id.coreaudio, device.id.c_str(), sizeof id.coreaudio);
    return true;
  }

 private:
  std::unique_ptr<DeviceWatcher> watcher_;
};

}  // namespace

std::unique_ptr<Output> makeSystemOutput() { return std::make_unique<SystemOutput>(); }

}  // namespace pixelplayer
