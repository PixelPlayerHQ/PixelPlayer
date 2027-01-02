// Uses the engine from many threads at once, with devices that come, go and change their sample
// rate. A sanitizer build of it finds races and bad memory use. Arguments: audio files.
#include <unistd.h>

#include <chrono>
#include <cmath>
#include <cstdio>
#include <random>
#include <thread>

#include "engine.h"

using namespace pixelplayer;

namespace {

/** A device that asks for sound as fast as it can, and that the test can unplug. */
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
        render_(context_, buffer.data(), 1 + static_cast<int>(frames_++ % 2048));
        for (const float sample : buffer) {
          if (!std::isfinite(sample) || std::abs(sample) > 1.0001f) bad_++;
        }
        std::this_thread::sleep_for(std::chrono::microseconds(200));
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

}  // namespace

int main(int argc, char** argv) {
  if (argc < 2) {
    fprintf(stderr, "usage: stress <audio files>\n");
    return 2;
  }
  const std::vector<std::string> files(argv + 1, argv + argc);
  auto owned = std::make_unique<FakeOutput>();
  FakeOutput* output = owned.get();
  Engine engine(std::move(owned));
  std::atomic<bool> isDone{false};
  std::atomic<int> started{0}, ended{0}, failed{0}, other{0};

  std::vector<std::thread> threads;
  for (unsigned seed = 0; seed < 4; seed++) {
    threads.emplace_back([&, seed] {
      std::mt19937 random(seed);
      const auto source = [&] { return Source{static_cast<int64_t>(random() % 1000), files[random() % files.size()], random() % 12 - 6.0}; };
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
