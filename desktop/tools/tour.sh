#!/bin/bash
# Walks through the packaged app with made-up songs, and takes a picture of every place:
#
#   tools/tour.sh <the program> <folder for the pictures> [command that takes one]
#
# The command gets the name of the file. Without it there are only the facts: whether the app starts,
# plays, shows every screen and ends by itself, and what it takes. No sound, and nothing outside of a
# temporary folder. It needs ffmpeg. When PIXELPLAYER_TRIAL_LIBRARY names what `native/build.sh trial`
# made, it also measures what a song costs while the window is there and nobody does anything, while the
# pointer moves, and while the window is hidden. The first picture shows the window as it opens, the others
# have it at TOUR_SIZE, which may be empty.
set -euo pipefail

app=$1 out=$2
size=${PIXELPLAYER_TRIAL_LIBRARY:+${TOUR_SIZE-1280x820}}
shift 2
mkdir -p "$out"
out=$(cd "$out" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
music=$work/Music

native() { if command -v cygpath >/dev/null; then cygpath -m "$1"; else echo "$1"; fi; }

# song <file> <title> <artist> <album> <number> <colour> <seconds> [lyrics]
song() {
  local file=$music/$1 cover=$work/cover.png
  mkdir -p "$(dirname "$file")"
  ffmpeg -v error -y -f lavfi -i "gradients=size=600x600:c0=$6:c1=white:duration=1:rate=1" -frames:v 1 "$cover" </dev/null
  ffmpeg -v error -y -f lavfi -i "sine=frequency=$((200 + $5 * 40)):duration=$7" -i "$cover" -map 0 -map 1 -c:v copy \
    -disposition:v attached_pic -metadata "title=$2" -metadata "artist=$3" -metadata "album=$4" -metadata "track=$5" \
    -metadata "date=2024" -metadata:s:v comment="Cover (front)" "$file" </dev/null
  if [[ -n ${8:-} ]]; then printf '%s\n' "$8" >"${file%.*}.lrc"; fi
}

lyrics='[00:00.00]A light goes over the water
[00:02.00]And the harbor is awake
[00:04.00]We count the boats until the morning
[00:06.00]Every road bends to the lake
[00:08.00]Well, now I am going to look back'
number=0
for title in "Harbor Lights" "Low Tide" "Paper Boats" "Northern Window" "The Long Way Round and Back Again Before the Morning Comes"; do
  number=$((number + 1))
  song "Nadira/Slow Water/0$number.flac" "$title" "Nadira" "Slow Water" $number 0x3060A0 180 "$lyrics"
done
number=0
for title in "Kum" "Yaprak" "Işık"; do
  number=$((number + 1))
  song "Gökçe/Yalnız Kuş/$title.mp3" "$title" "Gökçe" "Yalnız Kuş" $number 0xA04030 150
done
song "星/星を見たい.flac" "星を見たい" "星" "夜" 1 0x205030 140
song "Колокольня/Тихо.mp3" "Тихо" "Колокольня" "Река" 1 0x806020 130

places=(start songs album albums artists now lyrics equalizer settings menu mini)
steps="scan=$(native "$music") songs play wait=3 say=start wait=3 ${size:+size=$size} point=0.5,-200 wait=2 say=songs wait=3 album=1 wait=2 say=album wait=3"
steps+=" albums wait=2 say=albums wait=3 artists wait=2 say=artists wait=3 now wait=3 say=now wait=3 back wait=1"
steps+=" lyrics wait=2 say=lyrics wait=3 equalizer wait=2 say=equalizer wait=3 settings wait=2 say=settings wait=3"
steps+=" songs menu wait=1 say=menu wait=3 menu mini wait=3 say=mini wait=3 back wait=9"
if [[ -n ${PIXELPLAYER_TRIAL_LIBRARY:-} ]]; then
  library=$work/$(basename "$PIXELPLAYER_TRIAL_LIBRARY")
  cp "$PIXELPLAYER_TRIAL_LIBRARY" "$library"
  PIXELPLAYER_TRIAL_LIBRARY=$(native "$library")
  # Counts the frames, where there is such a thing.
  [[ $library == *.so ]] && export LD_PRELOAD=$library
  steps+=" say=resting wait=10 say=pointer"
  for x in 1 2 3 4 5; do steps+=" point=0.$x,0.5 wait=2"; done
  steps+=" say=hidden hide wait=10 say=shown show pause wait=3 say=paused wait=10"
else
  steps=${steps/point=0.5,-200 /}
  steps+=" cost=10"
fi
steps+=" say=end quit"

PIXELPLAYER_HOME=$(native "$work/data") PIXELPLAYER_AUDIO=null PIXELPLAYER_TRACE=1 PIXELPLAYER_TRIAL=$steps \
  "$app" >"$out/log.txt" 2>&1 &
process=$!
# A stuck app must not hold the machine for an hour.
(sleep 150 && kill -9 $process) 2>/dev/null &
watch=$!

seen=0
for place in "${places[@]}" end; do
  until grep -q "^trial [0-9]* $place" "$out/log.txt"; do
    if ! kill -0 $process 2>/dev/null; then
      echo "The app ended before it showed $place:" >&2
      cat "$out/log.txt" >&2
      exit 1
    fi
    sleep 0.2
  done
  [[ $place == end ]] && break
  if (($#)); then "$@" "$(native "$out/$place.png")"; fi
  seen=$((seen + 1))
done
code=0
wait $process || code=$?
kill $watch 2>/dev/null || true
unset LD_PRELOAD
cat "$out/log.txt"
if [[ -n ${library:-} ]]; then
  # Megabytes, percent of a core, and frames a second between two marks.
  awk '
    $1 == "S" { time = $2; memory += $3; cpu = $8; if (!count++) { first = time; cpuFirst = cpu } }
    $1 == "F" { frames++ }
    $1 == "M" {
      if (name != "" && count > 1) printf "%-10s %5.0f MB %6.1f %% %6.1f fps\n", name, memory / count / 1048576, (cpu - cpuFirst) / (time - first) / 10000, frames / (time - first)
      name = $3; count = memory = frames = 0
    }' "$library.log" | tee "$out/numbers.txt"
fi
echo "It showed $seen places and ended with $code."
exit $code
