#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <thread>

#include "output.h"

using namespace pixelplayer;

/** With a sound server, devices are added to it and taken away meanwhile. */
bool letsGoOfDevices() {
  std::atomic<int> changes{0};
  std::atomic<bool> isDone{false};
  const bool hasServer = system("pactl info >/dev/null 2>&1") == 0;
  std::thread plugging([&] {
    while (hasServer && !isDone) {
      if (system("pactl unload-module $(pactl load-module module-null-sink sink_name=stress) 2>/dev/null")) break;
    }
  });
  bool isGood = true;
  for (int i = 0; i < 50 && isGood; i++) {
    const auto output = makeSystemOutput();
    output->onChange([&] { changes++; });
    output->devices();
    std::this_thread::sleep_for(std::chrono::milliseconds(i % 2 ? 20 : 0));
    output->onChange(nullptr);
    const int before = changes;
    std::this_thread::sleep_for(std::chrono::milliseconds(3));
    if (changes != before) isGood = false;
  }
  isDone = true;
  plugging.join();
  if (!isGood) fprintf(stderr, "a change was reported after the end\n");
  if (hasServer && changes == 0) fprintf(stderr, "no change was reported\n");
  printf("sound server: %s, %d changes\n", hasServer ? "yes" : "no", changes.load());
  return isGood && (!hasServer || changes > 0);
}
