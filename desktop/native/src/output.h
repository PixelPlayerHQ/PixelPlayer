#pragma once

#include <functional>
#include <memory>
#include <string>
#include <vector>

namespace pixelplayer {

/** Where the sound goes. One thread uses it, but for devices() and the callbacks. */
class Output {
 public:
  struct Device {
    std::string id;
    std::string name;
    bool isDefault = false;
    int sampleRate = 0;
    bool operator==(const Device& other) const {
      return id == other.id && name == other.name && isDefault == other.isDefault && sampleRate == other.sampleRate;
    }
  };
  /** Fills [output] with interleaved stereo. Runs on the device's own thread. */
  using Render = void (*)(void* context, float* output, int frames);

  virtual ~Output() = default;

  /** What can play now. From any thread. */
  virtual std::vector<Device> devices() = 0;
  /** [onChange] is called from any thread when a device comes, goes or changes, or the default one does. */
  virtual void onChange(std::function<void()> onChange) { (void)onChange; }

  virtual bool open(const Device& device, Render render, void* context) = 0;
  virtual void close() = 0;
  virtual bool start() = 0;
  /** When it returns, render does not run any more. */
  virtual void stop() = 0;
  /** Of the open device. */
  virtual int sampleRate() const = 0;
  /** From the callback until its first frame is heard. */
  virtual int latencyFrames() const { return 0; }
};

/** The sound devices of the system, or one that makes no sound and only keeps time. */
std::unique_ptr<Output> makeSystemOutput();
std::unique_ptr<Output> makeNullOutput();

}  // namespace pixelplayer
