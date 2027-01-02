#include <cstdio>

#include "output.h"

using namespace pixelplayer;

/** Nothing can be plugged in here, so it only comes and goes. */
bool letsGoOfDevices() {
  size_t count = 0;
  for (int i = 0; i < 200; i++) {
    const auto output = makeSystemOutput();
    output->onChange([] {});
    count = output->devices().size();
    if (i % 2) output->onChange(nullptr);
  }
  printf("%zu sound devices\n", count);
  return true;
}
