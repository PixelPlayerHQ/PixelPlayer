#!/bin/bash
# Measures the packaged app in its real window against the limits in README.md.
#
#   tools/measure.sh [music folder]     ~/Music by default, which is only read
#
# Opens a window and takes the focus for about a minute and a half. Leave the window visible and the
# pointer outside of it: what is covered isn't drawn, and a pointer over the seek bar makes the window
# draw it. Plays without a sound, leaves Now Playing and the media keys alone, and keeps its index in
# a temporary folder, which a second run uses again.
set -euo pipefail
cd "$(dirname "$0")/.."
APP=$PWD/build/compose/binaries/main/graalvm-app/PixelPlayer.app
MUSIC=${1:-$HOME/Music}
HOME_FOLDER=${TMPDIR:-/tmp}/pixelplayer-measure
LOG=$HOME_FOLDER/log.txt
PID=
[[ -d $APP ]] || { echo "Build it first: ./gradlew createGraalvmNativeDistributable" >&2; exit 1; }
mkdir -p "$HOME_FOLDER"
trap '[[ -z $PID ]] || kill "$PID" 2>/dev/null' EXIT

# start <steps>: opens the app the way Finder does. The steps are in Trial.kt.
start() {
  : >"$LOG"
  open -n --stdout "$LOG" --stderr "$LOG" --env PIXELPLAYER_HOME="$HOME_FOLDER" --env PIXELPLAYER_AUDIO=null \
    --env PIXELPLAYER_TRACE=1 --env PIXELPLAYER_TRIAL="say=started $1" "$APP"
  await started 30
  PID=$(awk '/^trial/ { print $2; exit }' "$LOG")
}

# await <word> <seconds>: until the app says it
await() {
  for ((i = 0; i < $2 * 10; i++)); do
    grep -q "^trial .* $1\$" "$LOG" && return
    sleep 0.1
  done
  echo "The app did not get to '$1':" >&2
  cat "$LOG" >&2
  exit 1
}

quit() {
  kill "$PID"
  while kill -0 "$PID" 2>/dev/null; do sleep 0.1; done
  PID=
}

cpu_ms() { /bin/ps -o cputime= -p "$PID" | awk -F'[:.]' '{ print ($1 * 60 + $2) * 1000 + $3 * 10 }'; }

# measure <name>: memory now, CPU over the next 10 seconds
measure() {
  local memory before after
  memory=$(footprint "$PID" | awk '/Footprint:/ { for (i = 1; i < NF; i++) if ($i == "Footprint:") { print $(i + 1), $(i + 2); exit } }')
  before=$(cpu_ms)
  sleep 10
  after=$(cpu_ms)
  printf '%-34s %10s   CPU %5.1f %%\n' "$1" "$memory" "$(echo "($after - $before) / 100" | bc -l)"
}

if [[ ! -f $HOME_FOLDER/scanned ]]; then
  echo "Scanning $MUSIC ..."
  start "scan=$MUSIC say=scanned"
  await scanned 600
  quit
  touch "$HOME_FOLDER/scanned"
fi

echo
echo "Start, in milliseconds since the process exists. \"frame\" is when the window has its content."
start "wait=6 say=still wait=12 play wait=6 say=playing wait=12 page=60 albums wait=2 artists wait=2 songs wait=6 say=scrolled wait=12 now wait=6 say=now wait=12"
await still 30
grep '^start' "$LOG"
echo
measure "Nothing playing"
await playing 30
measure "Playing, songs"
await scrolled 60
measure "Playing, after the whole library"
await now 30
measure "Playing, Now Playing open"
footprint "$PID" | grep -E 'phys_footprint_peak|graphics|IOSurface|Malloc Small' | sed 's/^/    /'
quit
echo
du -sh "$APP" "$APP/Contents/MacOS/PixelPlayer" | sed "s#$PWD/##"
