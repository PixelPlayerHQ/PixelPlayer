#include <pulse/pulseaudio.h>

#include <cstring>
#include <functional>
#include <memory>
#include <mutex>
#include <string>
#include <utility>
#include <vector>

#include "library.h"
#include "miniaudio_output.h"

namespace pixelplayer {

namespace {

constexpr int kReconnectSeconds = 1;

#define PULSE_FUNCTIONS(F)                                                                                                     \
  F(threaded_mainloop_new) F(threaded_mainloop_free) F(threaded_mainloop_start) F(threaded_mainloop_stop)                      \
  F(threaded_mainloop_lock) F(threaded_mainloop_unlock) F(threaded_mainloop_wait) F(threaded_mainloop_signal)                  \
  F(threaded_mainloop_get_api) F(context_new) F(context_unref) F(context_connect) F(context_disconnect) F(context_get_state)   \
  F(context_set_state_callback) F(context_set_subscribe_callback) F(context_subscribe) F(context_get_server_info)              \
  F(context_get_sink_info_list) F(operation_unref) F(gettimeofday) F(timeval_add)

/** libpulse, which PipeWire answers too. */
struct Pulse : Library {
#define F(name) decltype(&pa_##name) name;
  PULSE_FUNCTIONS(F)
#undef F

  Pulse() : Library({"libpulse.so.0"}) {
#define F(name) find(name, "pa_" #name);
    PULSE_FUNCTIONS(F)
#undef F
  }
};

const Pulse& pulse() {
  static const Pulse library;
  return library;
}

/** Keeps the list of devices of the sound server, and tells when it changes. */
class SoundServer {
 public:
  explicit SoundServer(std::function<void()> onChange) : onChange_(std::move(onChange)) {
    if (!pulse().isComplete()) return;
    loop_ = pulse().threaded_mainloop_new();
    pulse().threaded_mainloop_start(loop_);
    pulse().threaded_mainloop_lock(loop_);
    connect();
    while (!isListed_ && context_) pulse().threaded_mainloop_wait(loop_);
    isFound_ = isListed_;
    pulse().threaded_mainloop_unlock(loop_);
  }

  ~SoundServer() {
    if (!loop_) return;
    pulse().threaded_mainloop_lock(loop_);
    disconnect();
    pulse().threaded_mainloop_unlock(loop_);
    pulse().threaded_mainloop_stop(loop_);
    pulse().threaded_mainloop_free(loop_);
  }

  /** There was one at the start. Should it go, it is waited for. */
  bool isFound() const { return isFound_; }

  std::vector<Output::Device> devices() {
    const std::lock_guard<std::mutex> lock(mutex_);
    return devices_;
  }

 private:
  // All of it on the thread of the loop, or with its lock.

  void connect() {
    context_ = pulse().context_new(pulse().threaded_mainloop_get_api(loop_), "PixelPlayer");
    pulse().context_set_state_callback(context_, [](pa_context*, void* self) { static_cast<SoundServer*>(self)->handleState(); }, this);
    if (pulse().context_connect(context_, nullptr, PA_CONTEXT_NOFLAGS, nullptr) < 0) handleLoss();
  }

  void disconnect() {
    if (!context_) return;
    pulse().context_set_state_callback(context_, nullptr, nullptr);
    pulse().context_set_subscribe_callback(context_, nullptr, nullptr);
    pulse().context_disconnect(context_);
    pulse().context_unref(context_);
    context_ = nullptr;
    isAsking_ = isOutdated_ = false;
  }

  void handleState() {
    const pa_context_state_t state = pulse().context_get_state(context_);
    if (state == PA_CONTEXT_FAILED || state == PA_CONTEXT_TERMINATED) {
      handleLoss();
    } else if (state == PA_CONTEXT_READY) {
      const auto onEvent = [](pa_context*, pa_subscription_event_type_t, uint32_t, void* self) { static_cast<SoundServer*>(self)->ask(); };
      pulse().context_set_subscribe_callback(context_, onEvent, this);
      const auto mask = static_cast<pa_subscription_mask_t>(PA_SUBSCRIPTION_MASK_SINK | PA_SUBSCRIPTION_MASK_SERVER);
      forget(pulse().context_subscribe(context_, mask, nullptr, nullptr));
      ask();
    }
  }

  /** Without a server at the start there is none. One that goes away later usually starts again. */
  void handleLoss() {
    disconnect();
    if (isFound_) {
      publish({});
      timeval time;
      pulse().timeval_add(pulse().gettimeofday(&time), kReconnectSeconds * PA_USEC_PER_SEC);
      pa_mainloop_api* api = pulse().threaded_mainloop_get_api(loop_);
      const auto onTime = [](pa_mainloop_api* api, pa_time_event* event, const timeval*, void* self) {
        api->time_free(event);
        static_cast<SoundServer*>(self)->connect();
      };
      api->time_new(api, &time, onTime, this);
    }
    pulse().threaded_mainloop_signal(loop_, 0);
  }

  /** For the default device and then for all of them. Events come in crowds, and one answer is enough for many. */
  void ask() {
    isOutdated_ = isAsking_;
    if (isAsking_) return;
    isAsking_ = true;
    forget(pulse().context_get_server_info(context_, [](pa_context*, const pa_server_info* info, void* self) {
      static_cast<SoundServer*>(self)->askForDevices(info && info->default_sink_name ? info->default_sink_name : "");
    }, this));
  }

  void askForDevices(const char* standard) {
    standard_ = standard;
    found_.clear();
    forget(pulse().context_get_sink_info_list(context_, [](pa_context*, const pa_sink_info* info, int end, void* self) {
      static_cast<SoundServer*>(self)->handleDevice(end ? nullptr : info);
    }, this));
  }

  void handleDevice(const pa_sink_info* info) {
    if (info) {
      found_.push_back({info->name, info->description ? info->description : info->name, standard_ == info->name, static_cast<int>(info->sample_spec.rate)});
      return;
    }
    isAsking_ = false;
    publish(std::move(found_));
    isListed_ = true;
    pulse().threaded_mainloop_signal(loop_, 0);
    if (isOutdated_) ask();
  }

  void publish(std::vector<Output::Device> devices) {
    {
      const std::lock_guard<std::mutex> lock(mutex_);
      if (devices_ == devices) return;
      devices_ = std::move(devices);
    }
    if (isListed_) onChange_();
  }

  static void forget(pa_operation* operation) {
    if (operation) pulse().operation_unref(operation);
  }

  const std::function<void()> onChange_;
  pa_threaded_mainloop* loop_ = nullptr;
  pa_context* context_ = nullptr;
  bool isFound_ = false;
  bool isListed_ = false;
  bool isAsking_ = false;
  bool isOutdated_ = false;
  std::string standard_;
  std::vector<Output::Device> found_;

  std::mutex mutex_;
  std::vector<Output::Device> devices_;
};

/** ALSA alone, which doesn't tell when something changes. Its "default" comes first. */
std::vector<Output::Device> alsaDevices() {
  std::vector<Output::Device> devices;
  const ma_backend backend = ma_backend_alsa;
  ma_context context;
  if (ma_context_init(&backend, 1, nullptr, &context) != MA_SUCCESS) return devices;
  const auto add = [](ma_context*, ma_device_type type, const ma_device_info* info, void* list) -> ma_bool32 {
    auto& devices = *static_cast<std::vector<Output::Device>*>(list);
    if (type == ma_device_type_playback) {
      devices.insert(info->isDefault ? devices.begin() : devices.end(), {info->id.alsa, info->name, bool(info->isDefault), 48'000});
    }
    return MA_TRUE;
  };
  ma_context_enumerate_devices(&context, add, &devices);
  ma_context_uninit(&context);
  return devices;
}

/** Through the sound server, PulseAudio or PipeWire, or through ALSA on a system without one. */
class SystemOutput final : public MiniaudioOutput {
 public:
  SystemOutput() : MiniaudioOutput(ma_backend_pulseaudio) {}

  std::vector<Device> devices() override {
    {
      const std::lock_guard<std::mutex> lock(serverMutex_);
      if (!server_) {
        server_ = std::make_unique<SoundServer>([this] {
          const std::lock_guard<std::mutex> lock(changeMutex_);
          if (onChange_) onChange_();
        });
        if (!server_->isFound()) setBackend(ma_backend_alsa);
      }
      if (server_->isFound()) return server_->devices();
    }
    return alsaDevices();
  }

  void onChange(std::function<void()> onChange) override {
    const std::lock_guard<std::mutex> lock(changeMutex_);
    onChange_ = std::move(onChange);
  }

  /**
   * For the sound server a period is all that it keeps ready, with what its device holds, and the
   * number of periods only tells how much it would take. For ALSA they make up the buffer.
   */
  int latencyFrames() const override {
    const bool isServer = device().pContext->backend == ma_backend_pulseaudio;
    return static_cast<int>(device().playback.internalPeriodSizeInFrames * (isServer ? 1 : device().playback.internalPeriods));
  }

 protected:
  bool nameDevice(const Device& device, ma_device_id& id) const override {
    // Both are in the same place with the same size.
    static_assert(sizeof id.pulse == sizeof id.alsa);
    strncpy(id.pulse, device.id.c_str(), sizeof id.pulse - 1);
    return true;
  }

 private:
  std::mutex changeMutex_;
  std::function<void()> onChange_;
  std::mutex serverMutex_;
  std::unique_ptr<SoundServer> server_;
};

}  // namespace

std::unique_ptr<Output> makeSystemOutput() { return std::make_unique<SystemOutput>(); }

}  // namespace pixelplayer
