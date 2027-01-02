#include "miniaudio_output.h"

namespace pixelplayer {

namespace {

/** Long, so that the CPU sleeps: nothing here has to react faster than a button. */
constexpr int kPeriodMs = 40;
/** Where a system shows who plays. */
constexpr const char* kAppName = "PixelPlayer";

class NullOutput final : public MiniaudioOutput {
 public:
  NullOutput() : MiniaudioOutput(ma_backend_null) {}
  std::vector<Device> devices() override { return {{"null", "No sound", true, 48'000}}; }

 protected:
  bool nameDevice(const Device&, ma_device_id&) const override { return false; }
};

}  // namespace

MiniaudioOutput::~MiniaudioOutput() {
  close();
  if (hasContext_) ma_context_uninit(&context_);
}

bool MiniaudioOutput::open(const Device& device, Render render, void* context) {
  if (!hasContext_) {
    ma_context_config config = ma_context_config_init();
    config.pulse.pApplicationName = kAppName;
    hasContext_ = ma_context_init(&backend_, 1, &config, &context_) == MA_SUCCESS;
    if (!hasContext_) return false;
  }
  render_ = render;
  renderContext_ = context;
  ma_device_id id = {};
  ma_device_config config = ma_device_config_init(ma_device_type_playback);
  config.playback.pDeviceID = nameDevice(device, id) ? &id : nullptr;
  config.playback.format = ma_format_f32;
  config.playback.channels = 2;
  config.playback.channelMixMode = ma_channel_mix_mode_simple;
  config.periodSizeInMilliseconds = kPeriodMs;
  config.performanceProfile = ma_performance_profile_conservative;
  config.noPreSilencedOutputBuffer = MA_TRUE;
  config.noClip = MA_TRUE;
  config.pulse.pStreamNamePlayback = kAppName;
  config.dataCallback = [](ma_device* self, void* output, const void*, ma_uint32 frames) {
    auto* me = static_cast<MiniaudioOutput*>(self->pUserData);
    me->render_(me->renderContext_, static_cast<float*>(output), static_cast<int>(frames));
  };
  config.pUserData = this;
  isOpen_ = ma_device_init(&context_, &config, &device_) == MA_SUCCESS;
  return isOpen_;
}

void MiniaudioOutput::close() {
  if (isOpen_) ma_device_uninit(&device_);
  isOpen_ = false;
}

std::unique_ptr<Output> makeNullOutput() { return std::make_unique<NullOutput>(); }

}  // namespace pixelplayer
