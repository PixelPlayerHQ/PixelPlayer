#include "output.h"

#include <AudioToolbox/AudioToolbox.h>
#include <CoreAudio/CoreAudio.h>
#include <dispatch/dispatch.h>

#define MA_ENABLE_ONLY_SPECIFIC_BACKENDS
#define MA_ENABLE_COREAUDIO
#define MA_ENABLE_NULL
#include MINIAUDIO_HEADER

#include <algorithm>
#include <cstring>
#include <memory>

namespace pixelplayer {

namespace {

/** Long, so that the CPU sleeps: nothing here has to react faster than a button. */
constexpr int kPeriodMs = 40;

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

/** Plays through miniaudio. The device is always named, so that miniaudio does not switch on its own. */
class MiniaudioOutput : public Output {
 public:
  explicit MiniaudioOutput(ma_backend backend) : backend_(backend) {}
  ~MiniaudioOutput() override {
    close();
    if (hasContext_) ma_context_uninit(&context_);
  }

  bool open(const Device& device, Render render, void* context) override {
    if (!hasContext_) {
      hasContext_ = ma_context_init(&backend_, 1, nullptr, &context_) == MA_SUCCESS;
      if (!hasContext_) return false;
    }
    render_ = render;
    renderContext_ = context;
    ma_device_id id = {};
    strlcpy(id.coreaudio, device.id.c_str(), sizeof id.coreaudio);
    ma_device_config config = ma_device_config_init(ma_device_type_playback);
    config.playback.pDeviceID = backend_ == ma_backend_null ? nullptr : &id;
    config.playback.format = ma_format_f32;
    config.playback.channels = 2;
    config.playback.channelMixMode = ma_channel_mix_mode_simple;
    config.periodSizeInMilliseconds = kPeriodMs;
    config.performanceProfile = ma_performance_profile_conservative;
    config.noPreSilencedOutputBuffer = MA_TRUE;
    config.noClip = MA_TRUE;
    config.dataCallback = [](ma_device* self, void* output, const void*, ma_uint32 frames) {
      auto* me = static_cast<MiniaudioOutput*>(self->pUserData);
      me->render_(me->renderContext_, static_cast<float*>(output), static_cast<int>(frames));
    };
    config.pUserData = this;
    isOpen_ = ma_device_init(&context_, &config, &device_) == MA_SUCCESS;
    return isOpen_;
  }

  void close() override {
    if (isOpen_) ma_device_uninit(&device_);
    isOpen_ = false;
  }

  bool start() override { return ma_device_start(&device_) == MA_SUCCESS; }
  void stop() override { ma_device_stop(&device_); }
  int sampleRate() const override { return static_cast<int>(device_.sampleRate); }

 protected:
  const ma_device& device() const { return device_; }

 private:
  ma_backend backend_;
  ma_context context_ = {};
  ma_device device_ = {};
  Render render_ = nullptr;
  void* renderContext_ = nullptr;
  bool hasContext_ = false;
  bool isOpen_ = false;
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

 private:
  std::unique_ptr<DeviceWatcher> watcher_;
};

class NullOutput final : public MiniaudioOutput {
 public:
  NullOutput() : MiniaudioOutput(ma_backend_null) {}
  std::vector<Device> devices() override { return {{"null", "No sound", true, 48'000}}; }
};

}  // namespace

std::unique_ptr<Output> makeSystemOutput() { return std::make_unique<SystemOutput>(); }
std::unique_ptr<Output> makeNullOutput() { return std::make_unique<NullOutput>(); }

}  // namespace pixelplayer
