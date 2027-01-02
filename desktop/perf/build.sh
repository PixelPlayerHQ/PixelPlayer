#!/bin/bash
# Builds the native half of the harness, perf/build/libpixelplayer_perf.dylib.
set -euo pipefail
cd "$(dirname "$0")"
JNI=$(/usr/libexec/java_home)/include
mkdir -p build
clang++ -arch arm64 -mmacosx-version-min=12.0 -std=c++17 -fobjc-arc -O2 -Wall -Wno-deprecated-declarations -dynamiclib \
  -isystem "$JNI" -isystem "$JNI/darwin" perf.mm -framework Cocoa -framework Metal -framework QuartzCore -o build/libpixelplayer_perf.dylib
