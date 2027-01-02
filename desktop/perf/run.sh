#!/bin/bash
# Runs the harness: perf/run.sh <folder for the index> <steps...>. The steps are in Perf.kt.
# JVM=1 runs it on the JVM, which is only good for finding out where something comes from.
# Opens no window, takes no focus and plays nothing. Songs are only read.
set -euo pipefail
cd "$(dirname "$0")/.."
export PIXELPLAYER_HOME=$1 PIXELPLAYER_AUDIO=null PIXELPLAYER_TRACE=1 MallocSpaceEfficient=1 PERF_LIBRARY=$PWD/perf/build/libpixelplayer_perf.dylib
shift
if [[ -n ${JVM:-} ]]; then
  exec java -XstartOnFirstThread --enable-native-access=ALL-UNNAMED -cp "$(cat build-perf/classpath.txt)" com.pixel.player.desktop.perf.PerfKt "$@"
fi
exec build-perf/compose/binaries/main/graalvm-app/PixelPlayer.app/Contents/MacOS/PixelPlayer "$@"
