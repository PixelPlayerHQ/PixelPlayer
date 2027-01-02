#!/bin/bash
# Uses the packaged app in its real window the way a person does, for about two minutes per window
# size, and prints what it took.
#
#   tools/measure.sh [-k] [-s small|large] [music folder]
#
#     -k      keeps what was measured, and says where
#     -s      only this window: small is 1280 x 820, large is maximized. Both by default
#     folder  ~/Music by default, which is only read
#
# Opens a window and takes the focus. Leave it visible and the pointer outside of it: what is covered
# isn't drawn. Plays without a sound, leaves Now Playing and the media keys alone, and keeps its index
# in a temporary folder, which the next run uses again. What runs is a copy of the app with a bundle id
# of its own and without a Dock icon, so that the system never takes it for the real one.
set -euo pipefail
cd "$(dirname "$0")/.."
APP=${PIXELPLAYER_APP:-$PWD/build/compose/binaries/main/graalvm-app/PixelPlayer.app}
SIZES="small large"
KEEPS=
while getopts ks: option; do
  case $option in
    k) KEEPS=1 ;;
    s) SIZES=$OPTARG ;;
    *) exit 2 ;;
  esac
done
shift $((OPTIND - 1))
MUSIC=${1:-$HOME/Music}
HOME_FOLDER=${TMPDIR:-/tmp}/pixelplayer-measure
OUT=$HOME_FOLDER/out
LOG=$OUT/log.txt
LIBRARY=$OUT/trial.dylib
TRIAL=$HOME_FOLDER/Trial.app
PID=
[[ -d $APP ]] || { echo "Build it first: ./gradlew createGraalvmNativeDistributable" >&2; exit 1; }
mkdir -p "$OUT"
# Also one that hangs before its first line.
trap 'pkill -9 -f "$TRIAL/Contents/MacOS/" || true' EXIT

JNI=$(/usr/libexec/java_home)/include
clang++ -arch arm64 -std=c++20 -fobjc-arc -O2 -Wno-deprecated-declarations -dynamiclib -isystem "$JNI" -isystem "$JNI/darwin" \
  tools/trial.mm -framework Cocoa -framework QuartzCore -framework Metal -o "$LIBRARY"

# start <steps>: opens the app the way Finder does. The steps are in Trial.kt.
start() {
  : >"$LOG"
  open -n --stdout "$LOG" --stderr "$LOG" --env PIXELPLAYER_HOME="$HOME_FOLDER" --env PIXELPLAYER_AUDIO=null \
    --env PIXELPLAYER_TRACE=1 --env DYLD_INSERT_LIBRARIES="$LIBRARY" \
    --env PIXELPLAYER_TRIAL_LIBRARY="$LIBRARY" --env PIXELPLAYER_TRIAL="say=started $1" "$TRIAL"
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

# look <word>: what the memory is made of when the app says it. It waits long enough for that.
look() {
  await "$1" 120
  vmmap -summary "$PID" >"$OUT/$SIZE-$1.vmmap" 2>/dev/null
  footprint "$PID" >"$OUT/$SIZE-$1.footprint" 2>/dev/null
}

VERSION="$APP $(stat -f '%m %z' "$APP/Contents/MacOS/PixelPlayer")"
if [[ ! -f $TRIAL.version || $(<"$TRIAL.version") != "$VERSION" ]]; then
  rm -rf "$TRIAL"
  cp -cR "$APP" "$TRIAL"
  /usr/libexec/PlistBuddy -c 'Set :CFBundleIdentifier com.pixel.player.desktop.trial' -c 'Add :LSUIElement bool true' "$TRIAL/Contents/Info.plist"
  codesign --force --sign - "$TRIAL"
  # The system checks a new app at its first start, which takes half a second.
  start "say=checked"
  await checked 30
  quit
  echo "$VERSION" >"$TRIAL.version"
fi

if [[ ! -f $HOME_FOLDER/scanned ]]; then
  echo "Scanning $MUSIC ..."
  start "scan=$MUSIC say=scanned"
  await scanned 600
  quit
  touch "$HOME_FOLDER/scanned"
fi

USE="wait=5 say=opened wait=2
  play wait=6 say=playing wait=5
  say=scroll-songs scroll=5 wait=1 scroll=-2 wait=1
  albums wait=1 say=scroll-albums scroll=4 wait=1 scroll=-2 wait=1
  say=pages album=3 wait=2 albums wait=1 album=12 wait=2 albums wait=1 album=30 wait=2 artists wait=1 scroll=1 wait=1
  songs wait=1 say=search search=love wait=2 search= wait=1
  say=now now lyrics wait=6 queue wait=3 back wait=1
  say=panels queue wait=2 lyrics wait=4 equalizer wait=3 songs wait=1
  say=mini mini wait=4 back wait=2
  say=again scroll=3 wait=1 albums wait=1 scroll=-3 wait=4 songs say=used wait=3
  say=visible wait=10 say=seekbar point=0.5,-27 wait=8 point=0.5,0.4 say=rest wait=30 say=rested wait=3
  say=paused-soon pause wait=3 say=paused wait=10 say=end wait=60"

for SIZE in $SIZES; do
  rm -f "$HOME_FOLDER/window.json"
  bounds='"x":100,"y":60,"width":1280,"height":820'
  [[ $SIZE == large ]] && bounds+=',"isMaximized":true'
  echo "{\"window\":{$bounds}}" >"$HOME_FOLDER/window.json"
  rm -f "$HOME_FOLDER"/player*.json
  start "$(tr -s ' \n' ' ' <<<"$USE" | sed 's/ $//')"
  for word in opened used rested; do look "$word"; done
  await end 120
  grep '^start' "$LOG" >"$OUT/$SIZE.start"
  cp "$LIBRARY.log" "$OUT/$SIZE.numbers"
  quit
  python3 tools/report.py "$OUT" "$SIZE"
done
[[ -z $KEEPS ]] || echo "Numbers in $OUT"
du -sh "$APP" "$APP/Contents/MacOS/PixelPlayer" | sed "s#$PWD/##"
