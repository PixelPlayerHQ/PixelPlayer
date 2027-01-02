#!/bin/bash
# Builds libpixelplayer_engine.dylib: FFmpeg (audio only, LGPL) and miniaudio, linked into our engine.
#   native/build.sh                  the library, in native/build/lib
#   native/build.sh uploads          compares the uploads of graphics.mm with those of Metal
#   native/build.sh stress <thread|address>   the stress program with that sanitizer, and runs it
# Does nothing that is already done.
set -euo pipefail
cd "$(dirname "$0")"

FFMPEG_VERSION=9.1
FFMPEG_SHA256=1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433
MINIAUDIO_VERSION=0.11.26
MINIAUDIO_SHA256=6b376c7fbb1352ba1e0e432ab66069b335ea9405e45cb6c30b97ef0f3c9c3e0e

BUILD=$PWD/build
TARGET=(-arch arm64 -mmacosx-version-min=12.0)
# Only for the JNI headers, which some runtimes leave out.
JNI=${JAVA_HOME:-}/include
[[ -f $JNI/jni.h ]] || JNI=$(/usr/libexec/java_home)/include

FFMPEG_OPTIONS=(
  --disable-everything --disable-autodetect --disable-programs --disable-doc --disable-debug
  --disable-network --disable-avdevice --disable-avfilter --disable-swscale --disable-iamf
  --enable-zlib --enable-pic --enable-protocol=file
  --enable-demuxer=flac,mp3,mov,aac,ogg,wav,w64,aiff,wv,ape
  --enable-parser=flac,mpegaudio,aac,opus,vorbis
  --enable-decoder=flac,alac,aac,mp3float,opus,vorbis,wavpack,ape
  --enable-decoder=pcm_u8,pcm_s8,pcm_s16le,pcm_s16be,pcm_s24le,pcm_s24be,pcm_s32le,pcm_s32be
  --enable-decoder=pcm_f32le,pcm_f32be,pcm_f64le,pcm_f64be,pcm_alaw,pcm_mulaw
)

# download <url> <file> <sha256>
download() {
  local file=$BUILD/downloads/$2
  if [[ ! -f $file ]]; then
    mkdir -p "$BUILD/downloads"
    curl -fsSL --retry 3 -o "$file.part" "$1"
    mv "$file.part" "$file"
  fi
  if ! shasum -a 256 -c - <<<"$3  $file" >/dev/null; then
    echo "$file does not have the pinned SHA-256, delete it and try again" >&2
    exit 1
  fi
}

build_ffmpeg() {
  local stamp="$FFMPEG_VERSION $FFMPEG_SHA256 ${TARGET[*]} ${FFMPEG_OPTIONS[*]}"
  [[ -f $BUILD/ffmpeg/stamp && $(<"$BUILD/ffmpeg/stamp") == "$stamp" ]] && return
  download "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz" "ffmpeg-$FFMPEG_VERSION.tar.xz" "$FFMPEG_SHA256"
  rm -rf "$BUILD/ffmpeg" "$BUILD/ffmpeg-src"
  mkdir -p "$BUILD/ffmpeg-src"
  tar xJf "$BUILD/downloads/ffmpeg-$FFMPEG_VERSION.tar.xz" -C "$BUILD/ffmpeg-src" --strip-components 1
  (
    cd "$BUILD/ffmpeg-src"
    ./configure --prefix="$BUILD/ffmpeg" --cc=clang --extra-cflags="${TARGET[*]}" --extra-ldflags="${TARGET[*]}" \
      "${FFMPEG_OPTIONS[@]}" >configure.log || { tail -n 20 configure.log ffbuild/config.log >&2; exit 1; }
    make -j"$(sysctl -n hw.perflevel0.physicalcpu)" install >make.log 2>&1 || { tail -n 40 make.log >&2; exit 1; }
  )
  rm -rf "$BUILD/ffmpeg-src"
  echo "$stamp" >"$BUILD/ffmpeg/stamp"
}

# compile <folder for the objects> <flags...>: all of src, each file on its own core.
compile() {
  local out=$1 source pids=()
  shift
  rm -rf "$out"
  mkdir -p "$out"
  for source in src/*.c src/*.cpp src/*.mm; do
    local standard=()
    [[ $source != *.c ]] && standard=(-std=c++17 -fno-exceptions -fno-rtti)
    [[ $source == *.mm ]] && standard+=(-fobjc-arc)
    clang "${TARGET[@]}" ${standard[@]+"${standard[@]}"} -g -Wall -Wextra -Wno-missing-field-initializers -Werror -fvisibility=hidden \
      -isystem "$BUILD/ffmpeg/include" -isystem "$BUILD/downloads" -isystem "$JNI" -isystem "$JNI/darwin" \
      -DMINIAUDIO_HEADER="\"miniaudio-$MINIAUDIO_VERSION.h\"" "$@" -c "$source" -o "$out/$(basename "$source").o" &
    pids+=($!)
  done
  for pid in "${pids[@]}"; do wait "$pid"; done
}

LIBRARIES=("$BUILD"/ffmpeg/lib/lib{avformat,avcodec,swresample,avutil}.a)
SYSTEM=(-lz -framework CoreAudio -framework AudioToolbox -framework CoreFoundation -framework CoreGraphics -framework Foundation -framework AppKit -framework UniformTypeIdentifiers -framework QuartzCore -framework Metal -framework IOSurface -framework Security -lobjc)

build_engine() {
  local library=$BUILD/lib/libpixelplayer_engine.dylib
  if [[ -f $library && -z $(find src build.sh "$BUILD/ffmpeg/stamp" -newer "$library") ]]; then return; fi
  compile "$BUILD/obj" -O3
  mkdir -p "$BUILD/lib"
  clang++ "${TARGET[@]}" -dynamiclib -o "$library.part" "$BUILD"/obj/*.o "${LIBRARIES[@]}" "${SYSTEM[@]}" \
    -install_name @rpath/libpixelplayer_engine.dylib -Wl,-dead_strip \
    -Wl,-exported_symbol,'_Java_*'
  strip -x "$library.part"
  codesign --force --sign - "$library.part" 2>/dev/null
  mv "$library.part" "$library"
}

# The songs are short and made up, one of them is broken. They play from files and from a server.
run_stress() {
  compile "$BUILD/stress-$1" -O1 -fsanitize="$1" -fno-omit-frame-pointer
  clang++ "${TARGET[@]}" -std=c++17 -g -O1 -fsanitize="$1" -Isrc -isystem "$BUILD/ffmpeg/include" test/stress.cpp "$BUILD/stress-$1"/*.o \
    "${LIBRARIES[@]}" "${SYSTEM[@]}" -o "$BUILD/stress-$1/stress"
  local songs=$BUILD/stress-songs
  if [[ ! -d $songs ]]; then
    mkdir -p "$songs"
    local input=(-v error -f lavfi -i "sine=frequency=300:sample_rate=44100:duration=4")
    ffmpeg "${input[@]}" -ac 2 "$songs/a.flac"
    ffmpeg "${input[@]}" -b:a 128k "$songs/b.mp3"
    ffmpeg "${input[@]}" -ar 48000 -b:a 96k "$songs/c.opus"
    ffmpeg "${input[@]}" -ar 96000 -c:a pcm_s24le "$songs/d.wav"
    ffmpeg "${input[@]}" -c:a aac "$songs/e.m4a"
    echo broken >"$songs/f.flac"
  fi
  exec 3< <(exec python3 test/server.py "$songs")
  local server=$! port
  trap "kill $server" EXIT
  read -r port <&3
  "$BUILD/stress-$1/stress" "$songs"/* "http://127.0.0.1:$port"/{f.flac,b.mp3,c.opus,d.wav,e.m4a,a.flac}
}

download "https://raw.githubusercontent.com/mackron/miniaudio/$MINIAUDIO_VERSION/miniaudio.h" \
  "miniaudio-$MINIAUDIO_VERSION.h" "$MINIAUDIO_SHA256"
build_ffmpeg
case ${1:-library} in
  library) build_engine ;;
  stress) run_stress "$2" ;;
  uploads)
    clang++ "${TARGET[@]}" -std=c++17 -fobjc-arc -O1 -Isrc -isystem "$JNI" -isystem "$JNI/darwin" test/uploads.mm "${SYSTEM[@]}" -o "$BUILD/uploads"
    "$BUILD/uploads"
    ;;
  *) echo "usage: $0 [uploads | stress thread|address]" >&2; exit 2 ;;
esac
