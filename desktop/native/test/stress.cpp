// Uses the engine from many threads at once, with devices that come, go and change their sample
// rate. A sanitizer build of it finds races and bad memory use. Arguments: audio files, and
// addresses of the same on a server.
#include <stdlib.h>
#include <unistd.h>

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <random>
#include <thread>

#include <CoreAudio/CoreAudio.h>

#include "engine.h"

using namespace pixelplayer;

namespace {

/** A device that the test can unplug. It asks for sound in real time, or as fast as it can. */
class FakeOutput final : public Output {
 public:
  ~FakeOutput() override { stop(); }

  std::vector<Device> devices() override {
    const std::lock_guard<std::mutex> lock(mutex_);
    std::vector<Device> devices = {{"speakers", "Speakers", !isPlugged_, 48'000}};
    if (isPlugged_) devices.push_back({"headphones", "Headphones", true, headphoneRate_});
    return devices;
  }

  void onChange(std::function<void()> onChange) override {
    const std::lock_guard<std::mutex> lock(mutex_);
    onChange_ = std::move(onChange);
  }

  void change(bool isPlugged, int rate) {
    const std::lock_guard<std::mutex> lock(mutex_);
    isPlugged_ = isPlugged;
    headphoneRate_ = rate;
    if (onChange_) onChange_();
  }

  bool open(const Device& device, Render render, void* context) override {
    rate_ = device.sampleRate;
    render_ = render;
    context_ = context;
    return true;
  }
  void close() override { stop(); }
  bool start() override {
    isRunning_ = true;
    thread_ = std::thread([this] {
      std::vector<float> buffer(4096);
      while (isRunning_) {
        const int frames = 1 + static_cast<int>(frames_++ % 2048);
        render_(context_, buffer.data(), frames);
        for (const float sample : buffer) {
          if (!std::isfinite(sample) || std::abs(sample) > 1.0001f) bad_++;
        }
        std::this_thread::sleep_for(std::chrono::microseconds(isHasty_ ? 200 : frames * 1'000'000LL / rate_));
      }
    });
    return true;
  }
  void stop() override {
    isRunning_ = false;
    if (thread_.joinable()) thread_.join();
  }
  int sampleRate() const override { return rate_; }
  int latencyFrames() const override { return 500; }

  std::atomic<int> bad_{0};
  std::atomic<bool> isHasty_{false};

 private:
  std::mutex mutex_;
  std::function<void()> onChange_;
  bool isPlugged_ = false;
  int headphoneRate_ = 44'100;
  int rate_ = 0;
  Render render_ = nullptr;
  void* context_ = nullptr;
  std::atomic<bool> isRunning_{false};
  unsigned frames_ = 0;
  std::thread thread_;
};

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

/** Comes and goes while devices change, and leaves no listener behind. */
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

/** A song that runs dry all the time while more of it arrives never gets louder or changes its sign. */
bool fadesIntoUnderruns() {
  Semaphore wake;
  Mixer mixer(wake);
  mixer.configure(48'000);
  Voice voice(1024);
  voice.durationFrames = INT32_MAX;
  voice.recoverySeconds = 0;
  mixer.send({MixerCommand::kSwitch, &voice, 1});
  mixer.send({MixerCommand::kPlay});
  std::atomic<bool> isDone{false};
  std::thread producer([&] {
    const float samples[] = {0.5f, 0.5f, 0.5f, 0.5f, 0.5f, 0.5f};
    while (!isDone) voice.ring.write(samples, 3);
  });
  int bad = 0;
  for (int i = 0; i < 200'000; i++) {
    float output[2 * 64];
    mixer.render(output, 64, 0);
    for (const float sample : output) bad += !(sample >= 0 && sample <= 0.5f);
  }
  isDone = true;
  producer.join();
  if (bad) fprintf(stderr, "%d bad samples in underruns\n", bad);
  return bad == 0;
}

Source makeSource(int64_t token, const std::string& file, double gainDb) {
  Source source{token, file, gainDb};
  if (file.compare(0, 7, "http://") != 0) return source;
  char path[] = "/tmp/pixelplayer-stress-XXXXXX";
  ::close(mkstemp(path));
  HttpRequest request;
  request.url = file;
  source.remote = std::make_shared<RemoteFile>(path, request, 4'000);
  // What is open stays.
  unlink(path);
  if (token % 2) source.remote->load();
  return source;
}

/** Plays on headphones, pulls them out, puts others in and changes their rate: the song goes on where it was. */
bool survivesDeviceChanges(const std::string& file) {
  const bool isRemote = file.compare(0, 7, "http://") == 0;
  auto owned = std::make_unique<FakeOutput>();
  FakeOutput* output = owned.get();
  output->change(true, 44'100);
  Engine engine(std::move(owned));
  engine.play(makeSource(1, file, 0), 1'000, false);
  const auto wait = [](int ms) { std::this_thread::sleep_for(std::chrono::milliseconds(ms)); };
  wait(400);
  int64_t position = engine.positionMs();
  // A server may take its time, here and after each change.
  bool isGood = position >= (isRemote ? 1'000 : 1'200) && position < 1'500;
  const std::pair<bool, int> changes[] = {{false, 44'100}, {true, 96'000}, {true, 44'100}};
  for (const auto& [isPlugged, rate] : changes) {
    output->change(isPlugged, rate);
    wait(300);
    const int64_t now = engine.positionMs();
    isGood = isGood && now >= position + (isRemote ? -5 : 100) && now < position + 400;
    position = now;
  }
  engine.setPlaying(false);
  wait(300);
  position = engine.positionMs();
  output->change(false, 44'100);
  wait(100);
  isGood = isGood && std::abs(engine.positionMs() - position) <= 1;
  if (!isGood) fprintf(stderr, "the position was lost at a device change, near %lld ms\n", static_cast<long long>(position));
  return isGood;
}

}  // namespace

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

int main(int argc, char** argv) {
  if (argc < 2) {
    fprintf(stderr, "usage: stress <audio files>\n");
    return 2;
  }
  const std::vector<std::string> files(argv + 1, argv + argc);
  if (!letsGoOfDevices() || !fadesIntoUnderruns()) return 1;
  if (!survivesDeviceChanges(files[0]) || !survivesDeviceChanges(files.back())) return 1;
  auto owned = std::make_unique<FakeOutput>();
  FakeOutput* output = owned.get();
  output->isHasty_ = true;
  Engine engine(std::move(owned));
  std::atomic<bool> isDone{false};
  std::atomic<int> started{0}, ended{0}, failed{0}, other{0};

  std::vector<std::thread> threads;
  for (unsigned seed = 0; seed < 4; seed++) {
    threads.emplace_back([&, seed] {
      std::mt19937 random(seed);
      const auto source = [&] { return makeSource(static_cast<int64_t>(random() % 1000), files[random() % files.size()], random() % 12 - 6.0); };
      while (!isDone) {
        switch (random() % 12) {
          case 0: engine.play(source(), random() % 3 ? 0 : random() % 5'000, random() % 5 == 0); break;
          case 1: case 2: engine.setNext(random() % 6 ? std::optional(source()) : std::nullopt); break;
          case 3: engine.setPlaying(false); break;
          case 4: case 5: engine.setPlaying(true); break;
          case 6: case 7: engine.seek(random() % 8'000); break;
          case 8: if (random() % 4 == 0) engine.stop(); break;
          case 9: {
            Settings settings;
            settings.volume = (random() % 11) / 10.0;
            settings.crossfadeMs = random() % 2 ? 0 : static_cast<int>(random() % 3'000);
            settings.equalizer.isEnabled = random() % 2;
            for (double& band : settings.equalizer.bandsDb) band = static_cast<double>(random() % 25) - 12;
            engine.update(settings);
            break;
          }
          case 10: engine.selectOutput(random() % 2 ? "" : "headphones"); break;
          default: output->change(random() % 2, random() % 2 ? 44'100 : 96'000); break;
        }
        for (int i = 0; i < 20; i++) {
          if (engine.positionMs() < 0) abort();
        }
        std::this_thread::sleep_for(std::chrono::microseconds(random() % 20'000));
      }
    });
  }
  std::thread events([&] {
    while (const auto event = engine.nextEvent(true)) {
      (event->kind == Event::kStarted ? started : event->kind == Event::kEnded ? ended : event->kind == Event::kFailed ? failed : other)++;
    }
  });
  std::this_thread::sleep_for(std::chrono::seconds(20));
  isDone = true;
  for (std::thread& thread : threads) thread.join();
  const int bad = output->bad_;
  engine.close();
  events.join();
  printf("started %d, ended %d, failed %d, other events %d, bad samples %d\n", started.load(), ended.load(), failed.load(), other.load(), bad);
  return bad == 0 && started > 50 ? 0 : 1;
}
