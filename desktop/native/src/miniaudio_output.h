#pragma once

#include "miniaudio.h"
#include "output.h"

namespace pixelplayer {

/** Plays through miniaudio. The device is always named, so that miniaudio does not switch on its own. */
class MiniaudioOutput : public Output {
 public:
  explicit MiniaudioOutput(ma_backend backend) : backend_(backend) {}
  ~MiniaudioOutput() override;

  bool open(const Device& device, Render render, void* context) override;
  void close() override;
  bool start() override { return ma_device_start(&device_) == MA_SUCCESS; }
  void stop() override { ma_device_stop(&device_); }
  int sampleRate() const override { return static_cast<int>(device_.sampleRate); }

 protected:
  const ma_device& device() const { return device_; }
  /** What miniaudio calls [device]. False for the only one there is. */
  virtual bool nameDevice(const Device& device, ma_device_id& id) const = 0;
  void setBackend(ma_backend backend) { backend_ = backend; }

 private:
  ma_backend backend_;
  ma_context context_ = {};
  ma_device device_ = {};
  Render render_ = nullptr;
  void* renderContext_ = nullptr;
  bool hasContext_ = false;
  bool isOpen_ = false;
};

}  // namespace pixelplayer
