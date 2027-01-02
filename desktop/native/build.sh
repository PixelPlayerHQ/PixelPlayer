#!/bin/bash
# Builds the engine for the system it runs on, with FFmpeg (audio only, LGPL) and miniaudio in it:
# libpixelplayer_engine.dylib, libpixelplayer_engine.so or pixelplayer_engine.dll.
#   native/build.sh                  the library, in native/build/lib
#   native/build.sh trial            what Trial.kt needs on Linux and Windows, in native/build/trial
#   native/build.sh stress <thread|address>   the stress program with that sanitizer, and runs it
#   native/build.sh systems          asks the library for what it does through the system: HTTP, files, secrets, sound
#   native/build.sh desktop          changes settings, opens dialogs and takes pictures of them. Only for the CI
#   native/build.sh uploads          compares the uploads of graphics.mm with those of Metal (macOS)
# Does nothing that is already done.
#
# Linux needs clang, nasm, make and the headers of libpulse, GLib and libcurl, which the library then
# looks for when it runs. Windows needs clang, the build tools of Visual Studio and MSYS2 with make,
# nasm and diffutils. It may be started in Git Bash.
set -euo pipefail
cd "$(dirname "$0")"

FFMPEG_VERSION=9.1
FFMPEG_SHA256=1a4d394ae63d190a526cd052eb4415c156b5c5e2df37efab41a7de0b8fde2433
MINIAUDIO_VERSION=0.11.26
MINIAUDIO_SHA256=6b376c7fbb1352ba1e0e432ab66069b335ea9405e45cb6c30b97ef0f3c9c3e0e
ZLIB_VERSION=1.4
ZLIB_SHA256=4f11c512053d7bab8d9e9b89bde3575add3e4c50a383b42ef6cb837035fc5a7c

BUILD=$PWD/build
# Only for the JNI headers, which some runtimes leave out.
JNI=${JAVA_HOME:-}/include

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

CPP=(-std=c++17 -fno-exceptions -fno-rtti)

# What the systems differ in:
#   TARGET    flags of every compilation and link
#   FLAGS     flags for our own sources
#   SOURCES   folders in src
#   LINK      what the library is linked with, beside FFmpeg
#   SHARED    how the library is linked, and that it gives out the functions for Java and nothing else
case $(uname -s) in
  Darwin)
    SYSTEM=macos JNI_SYSTEM=darwin LIBRARY=libpixelplayer_engine.dylib
    [[ -f $JNI/jni.h ]] || JNI=$(/usr/libexec/java_home)/include
    JOBS=$(sysctl -n hw.perflevel0.physicalcpu)
    TARGET=(-arch arm64 -mmacosx-version-min=12.0)
    FLAGS=(-DMA_ENABLE_COREAUDIO -DMA_NO_RUNTIME_LINKING)
    SOURCES=(src src/posix src/macos)
    LINK=(-lz -framework CoreAudio -framework AudioToolbox -framework CoreFoundation -framework CoreGraphics -framework Foundation -framework AppKit -framework UniformTypeIdentifiers -framework QuartzCore -framework Metal -framework IOSurface -framework Security -lobjc)
    SHARED=(-dynamiclib -install_name "@rpath/$LIBRARY" -Wl,-dead_strip -Wl,-exported_symbol,'_Java_*')
    ;;
  Linux)
    SYSTEM=linux JNI_SYSTEM=linux LIBRARY=libpixelplayer_engine.so
    [[ -f $JNI/jni.h ]] || JNI=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")/include
    JOBS=$(nproc)
    TARGET=(-fPIC -pthread)
    FLAGS=(-DMA_ENABLE_PULSEAUDIO -DMA_ENABLE_ALSA -ffunction-sections -fdata-sections)
    for folder in $(pkg-config --cflags-only-I libpulse gio-2.0 libcurl); do FLAGS+=(-isystem "${folder#-I}"); done
    SOURCES=(src src/posix src/linux)
    LINK=("$BUILD/zlib/libz.a" -ldl -lm)
    # The C++ library goes into ours: that of the system may be older than the one of the compiler.
    SHARED=(-shared -static-libstdc++ -static-libgcc -Wl,-soname,"$LIBRARY" -Wl,-Bsymbolic -Wl,--gc-sections -Wl,--no-undefined
      -Wl,-z,relro -Wl,-z,now -Wl,--version-script="$BUILD/exports")
    ;;
  MINGW* | MSYS*)
    # FFmpeg's build needs a make that lives in the same world as its shell, which Git Bash has none of.
    if ! command -v make >/dev/null; then
      [[ -x /c/msys64/usr/bin/make && -z ${PIXELPLAYER_MSYS:-} ]] || { echo "make is missing. In MSYS2: pacman -S make nasm diffutils" >&2; exit 1; }
      PIXELPLAYER_MSYS=1 exec /c/msys64/usr/bin/bash.exe -c 'PATH=/usr/bin:$PATH exec bash build.sh "$@"' build.sh "$@"
    fi
    SYSTEM=windows JNI_SYSTEM=win32 LIBRARY=pixelplayer_engine.dll
    # With a drive at the start, so that programs of both worlds understand it.
    BUILD=$(cygpath -m "$BUILD")
    JNI=$(cygpath -m "$JNI")
    JOBS=$(nproc)
    # The C++ library of Visual Studio wants a clang as new as its own, so that one comes first.
    VISUAL_STUDIO=$("/c/Program Files (x86)/Microsoft Visual Studio/Installer/vswhere.exe" -latest -products '*' -property installationPath | tr -d '\r')
    PATH="$(cygpath -u "$VISUAL_STUDIO")/VC/Tools/Llvm/x64/bin:$PATH:/c/Program Files/LLVM/bin"
    # The C runtime goes into the library, so that nobody has to install one.
    TARGET=(--target=x86_64-pc-windows-msvc -fms-runtime-lib=static)
    FLAGS=(-DMA_ENABLE_WASAPI -DUNICODE -D_UNICODE -DNOMINMAX -DWIN32_LEAN_AND_MEAN -D_WIN32_WINNT=0x0A00 -DWINVER=0x0A00
      -D_USE_MATH_DEFINES -D_CRT_SECURE_NO_WARNINGS -D_HAS_EXCEPTIONS=0 -D_HAS_STATIC_RTTI=0)
    SOURCES=(src src/windows)
    LINK=("$BUILD/zlib/z.lib" -fuse-ld=lld -ladvapi32 -lbcrypt -liphlpapi -lmincore -lole32 -lshell32 -luser32 -luuid -lwinhttp)
    SHARED=(-shared -Wl,/OPT:REF -Wl,/OPT:ICF -Wl,/IMPLIB:"$BUILD/obj/pixelplayer_engine.lib")
    ;;
  *) echo "There is no engine for $(uname -s)" >&2; exit 1 ;;
esac

# download <url> <file> <sha256>
download() {
  local file=$BUILD/downloads/$2
  if [[ ! -f $file ]]; then
    mkdir -p "$BUILD/downloads"
    curl -fsSL --retry 3 -o "$file.part" "$1"
    mv "$file.part" "$file"
  fi
  local sum
  sum=$(shasum -a 256 <"$file" 2>/dev/null || sha256sum <"$file")
  if [[ ${sum%% *} != "$3" ]]; then
    echo "$file does not have the pinned SHA-256, delete it and try again" >&2
    exit 1
  fi
}

# unpack <archive> <folder>. Without naming a path to tar, which takes the D: of one for a computer.
unpack() {
  rm -rf "$2"
  mkdir -p "$2"
  (cd "$2" && tar xJ --strip-components 1) <"$BUILD/downloads/$1"
}

# macOS has it. Elsewhere it is not certain to be there.
build_zlib() {
  [[ $SYSTEM == macos ]] && return
  local library=$BUILD/zlib/libz.a stamp="$ZLIB_VERSION $ZLIB_SHA256 ${TARGET[*]}"
  [[ $SYSTEM == windows ]] && library=$BUILD/zlib/z.lib
  [[ -f $BUILD/zlib/stamp && $(<"$BUILD/zlib/stamp") == "$stamp" ]] && return
  download "https://github.com/madler/zlib/releases/download/v$ZLIB_VERSION/zlib-$ZLIB_VERSION.tar.xz" "zlib-$ZLIB_VERSION.tar.xz" "$ZLIB_SHA256"
  rm -rf "$BUILD/zlib"
  unpack "zlib-$ZLIB_VERSION.tar.xz" "$BUILD/zlib/src"
  local part objects=()
  # Without its functions for files of its own, which begin with gz.
  for part in adler32 crc32 deflate inffast inflate inftrees trees uncompr zutil; do
    clang "${TARGET[@]}" -O3 -w -c "$BUILD/zlib/src/$part.c" -o "$BUILD/zlib/$part.o"
    objects+=("$BUILD/zlib/$part.o")
  done
  cp "$BUILD"/zlib/src/{zlib,zconf}.h "$BUILD/zlib"
  if [[ $SYSTEM == windows ]]; then llvm-ar rcs "$library" "${objects[@]}"; else ar rcs "$library" "${objects[@]}"; fi
  rm -rf "$BUILD/zlib/src" "${objects[@]}"
  echo "$stamp" >"$BUILD/zlib/stamp"
}

build_ffmpeg() {
  local stamp="$FFMPEG_VERSION $FFMPEG_SHA256 ${TARGET[*]} ${FFMPEG_OPTIONS[*]}"
  [[ -f $BUILD/ffmpeg/stamp && $(<"$BUILD/ffmpeg/stamp") == "$stamp" ]] && return
  download "https://ffmpeg.org/releases/ffmpeg-$FFMPEG_VERSION.tar.xz" "ffmpeg-$FFMPEG_VERSION.tar.xz" "$FFMPEG_SHA256"
  rm -rf "$BUILD/ffmpeg"
  unpack "ffmpeg-$FFMPEG_VERSION.tar.xz" "$BUILD/ffmpeg-src"
  local compile="${TARGET[*]}" link="${TARGET[*]}" options=()
  if [[ $SYSTEM != macos ]]; then
    compile+=" -I$BUILD/zlib"
    link+=" -L$BUILD/zlib"
  fi
  if [[ $SYSTEM == windows ]]; then
    link+=" -fuse-ld=lld"
    options=(--target-os=win64 --arch=x86_64 --ar=llvm-ar --nm=llvm-nm --ranlib=llvm-ranlib)
  fi
  (
    cd "$BUILD/ffmpeg-src"
    ./configure --prefix="$(cd .. && pwd)/ffmpeg" --cc=clang --extra-cflags="$compile" --extra-ldflags="$link" \
      ${options[@]+"${options[@]}"} "${FFMPEG_OPTIONS[@]}" >configure.log || { tail -n 20 configure.log ffbuild/config.log >&2; exit 1; }
    # With V=1 it prints the commands. What it prints otherwise makes some of them too long for Windows.
    make V=1 -j"$JOBS" install >make.log 2>&1 || { tail -n 40 make.log >&2; exit 1; }
  )
  rm -rf "$BUILD/ffmpeg-src"
  echo "$stamp" >"$BUILD/ffmpeg/stamp"
}

# compile <folder for the objects> <flags...>: all sources for this system, each file on its own core.
compile() {
  local out=$1 folder source pids=()
  shift
  rm -rf "$out"
  mkdir -p "$out"
  for folder in "${SOURCES[@]}"; do
    for source in "$folder"/*.c "$folder"/*.cpp "$folder"/*.mm; do
      [[ -f $source ]] || continue
      local standard=()
      [[ $source != *.c ]] && standard=("${CPP[@]}")
      [[ $source == *.mm ]] && standard+=(-fobjc-arc)
      clang "${TARGET[@]}" ${standard[@]+"${standard[@]}"} -g -Wall -Wextra -Wno-missing-field-initializers -Werror -fvisibility=hidden \
        -Isrc -isystem "$BUILD/ffmpeg/include" -isystem "$BUILD/downloads" -isystem "$JNI" -isystem "$JNI/$JNI_SYSTEM" \
        -DMINIAUDIO_HEADER="\"miniaudio-$MINIAUDIO_VERSION.h\"" "${FLAGS[@]}" "$@" -c "$source" -o "$out/$(basename "$folder")-$(basename "$source").o" &
      pids+=($!)
    done
  done
  for pid in "${pids[@]}"; do wait "$pid"; done
}

LIBRARIES=("$BUILD"/ffmpeg/lib/lib{avformat,avcodec,swresample,avutil}.a)
# FFmpeg calls them like this for compilers that link with the libraries of Microsoft.
[[ $SYSTEM == windows ]] && LIBRARIES=("$BUILD"/ffmpeg/lib/{avformat,avcodec,swresample,avutil}.lib)

# What [library] needs of the system.
needs() {
  case $SYSTEM in
    macos) otool -L "$library.part" ;;
    linux) objdump -p "$library.part" | grep NEEDED ;;
    windows) llvm-readobj --coff-imports "$library.part" | grep '^  Name:' ;;
  esac
}

build_engine() {
  local library=$BUILD/lib/$LIBRARY
  if [[ -f $library && -z $(find src build.sh "$BUILD/ffmpeg/stamp" -newer "$library") ]]; then return; fi
  compile "$BUILD/obj" -O3
  mkdir -p "$BUILD/lib"
  [[ $SYSTEM == linux ]] && echo '{ global: Java_*; local: *; };' >"$BUILD/exports"
  clang++ "${TARGET[@]}" "${SHARED[@]}" -o "$library.part" "$BUILD"/obj/*.o "${LIBRARIES[@]}" "${LINK[@]}"
  case $SYSTEM in
    macos)
      strip -x "$library.part"
      codesign --force --sign - "$library.part" 2>/dev/null
      ;;
    linux)
      strip --strip-unneeded "$library.part"
      # Ubuntu 22.04 has this version of the C library.
      local newest
      newest=$(objdump -T "$library.part" | grep -o 'GLIBC_[0-9.]*' | sort -Vu | tail -n 1)
      if [[ $(printf '%s\n' "$newest" GLIBC_2.35 | sort -V | tail -n 1) != GLIBC_2.35 ]]; then
        echo "$LIBRARY needs $newest, which Ubuntu 22.04 does not have. Build it there" >&2
        [[ -z ${GITHUB_ACTIONS:-} ]] || exit 1
      fi
      ;;
    windows)
      if needs | grep -iE 'vcruntime|msvcp|api-ms-win-crt'; then
        echo "$LIBRARY needs a runtime of Visual Studio, which not every Windows has" >&2
        exit 1
      fi
      ;;
  esac
  if [[ -n ${GITHUB_ACTIONS:-} ]]; then
    wc -c "$library.part"
    needs
  fi
  mv "$library.part" "$library"
}

build_trial() {
  local out=$BUILD/trial/libtrial.so folder flags=() links=()
  case $SYSTEM in
    macos) echo "On macOS it is tools/trial.mm, which tools/measure.sh builds" >&2; exit 2 ;;
    linux)
      for folder in $(pkg-config --cflags-only-I gtk+-3.0); do flags+=(-isystem "${folder#-I}"); done
      links=(-lgtk-3 -lgdk-3 -lgobject-2.0 -lglib-2.0 -ldl)
      ;;
    windows)
      out=$BUILD/trial/trial.dll
      links=(-fuse-ld=lld -ldxgi -ldxguid -luser32 -Wl,/IMPLIB:"$BUILD/trial/trial.lib")
      ;;
  esac
  mkdir -p "$BUILD/trial"
  clang++ "${TARGET[@]}" "${FLAGS[@]}" ${flags[@]+"${flags[@]}"} "${CPP[@]}" -O2 -Wall -Wextra -Wno-missing-field-initializers -Werror -fvisibility=hidden \
    -isystem "$JNI" -isystem "$JNI/$JNI_SYSTEM" -shared trial/trial.cpp trial/$SYSTEM.cpp "${links[@]}" -o "$out"
}

# The songs are short and made up, one of them is broken.
SONGS=$BUILD/songs
make_songs() {
  [[ -d $SONGS ]] && return
  mkdir -p "$SONGS.part"
  local input=(-v error -f lavfi -i "sine=frequency=300:sample_rate=44100:duration=4")
  ffmpeg "${input[@]}" -ac 2 "$SONGS.part/a.flac"
  ffmpeg "${input[@]}" -b:a 128k "$SONGS.part/b.mp3"
  ffmpeg "${input[@]}" -ar 48000 -b:a 96k "$SONGS.part/c.opus"
  ffmpeg "${input[@]}" -ar 96000 -c:a pcm_s24le "$SONGS.part/d.wav"
  ffmpeg "${input[@]}" -c:a aac "$SONGS.part/e.m4a"
  ffmpeg "${input[@]}" -af aloop=loop=14:size=176400 "$SONGS.part/g.flac"
  echo broken >"$SONGS.part/f.flac"
  mv "$SONGS.part" "$SONGS"
}

# The machines of the CI have no sound card, and a sound server only if it is started.
start_sound_server() {
  [[ $SYSTEM == linux && -n ${GITHUB_ACTIONS:-} && -z ${PULSE_SERVER:-} ]] || return 0
  pactl info >/dev/null 2>&1 || pulseaudio --start --exit-idle-time=-1
  pactl info | grep '^Server Name' || true
}

# They play from files and from a server.
run_stress() {
  local out=$BUILD/stress-$1 sanitizer=(-fsanitize="$1" -fno-omit-frame-pointer)
  compile "$out" -O1 "${sanitizer[@]}"
  clang++ "${TARGET[@]}" "${FLAGS[@]}" "${CPP[@]}" -g -O1 "${sanitizer[@]}" -Isrc -isystem "$BUILD/ffmpeg/include" test/stress.cpp test/$SYSTEM/devices.cpp \
    "$out"/*.o "${LIBRARIES[@]}" "${LINK[@]}" -o "$out/stress.exe"
  make_songs
  start_sound_server
  local python=python3
  command -v python3 >/dev/null || python=python
  exec 3< <(exec $python test/server.py "$SONGS")
  local server=$! port
  trap "kill $server" EXIT
  read -r port <&3
  port=${port%$'\r'}
  if [[ $SYSTEM == windows ]]; then
    # Windows looks here for the library of the sanitizer.
    PATH="$(cygpath -u "$(clang --print-resource-dir)")/lib/windows:$PATH"
  elif [[ $SYSTEM == linux ]]; then
    # These are not built with the sanitizer, so it doesn't see what they lock.
    printf 'race:%s\n' libpulse libcurl libgio libglib >"$out/suppressions"
    export TSAN_OPTIONS=suppressions=$out/suppressions
  fi
  "$out/stress.exe" "$SONGS"/{a.flac,b.mp3,c.opus,d.wav,e.m4a,f.flac} "http://127.0.0.1:$port"/{f.flac,b.mp3,c.opus,d.wav,e.m4a,a.flac}
}

# run_systems [folder for pictures]
run_systems() {
  build_engine
  make_songs
  start_sound_server
  local java=${JAVA_HOME:+$JAVA_HOME/bin/}java
  "$java" --enable-native-access=ALL-UNNAMED -Dstdout.encoding=UTF-8 test/systems/com/pixel/player/desktop/Systems.java "$BUILD/lib/$LIBRARY" "$SONGS" "$@"
}

# Without the sound server, and with a device of ALSA that takes everything at once.
run_alsa() {
  echo '</usr/share/alsa/alsa.conf>
pcm.!default { type null }' >"$BUILD/asound.conf"
  PULSE_SERVER=unix:/nowhere ALSA_CONFIG_PATH=$BUILD/asound.conf run_systems alsa
}

run_desktop() {
  if [[ $SYSTEM == linux ]]; then
    [[ -n ${DISPLAY:-} ]] || exec xvfb-run -a -s "-screen 0 1280x900x24" ./build.sh desktop
    # The services of the bus are started without these otherwise.
    export XDG_CURRENT_DESKTOP=GNOME
    dbus-update-activation-environment DISPLAY XAUTHORITY XDG_CURRENT_DESKTOP
    openbox &
    trap "kill $!" EXIT
  fi
  run_systems "$BUILD/desktop"
}

download "https://raw.githubusercontent.com/mackron/miniaudio/$MINIAUDIO_VERSION/miniaudio.h" \
  "miniaudio-$MINIAUDIO_VERSION.h" "$MINIAUDIO_SHA256"
build_zlib
build_ffmpeg
case ${1:-library} in
  library) build_engine ;;
  trial) build_trial ;;
  stress) run_stress "$2" ;;
  systems)
    run_systems
    [[ $SYSTEM != linux || -z ${GITHUB_ACTIONS:-} ]] || run_alsa
    ;;
  desktop) run_desktop ;;
  uploads)
    clang++ "${TARGET[@]}" -std=c++17 -fobjc-arc -O1 -Isrc/macos -isystem "$JNI" -isystem "$JNI/darwin" test/macos/uploads.mm "${LINK[@]}" -o "$BUILD/uploads"
    "$BUILD/uploads"
    ;;
  *) echo "usage: $0 [trial | stress thread|address | systems | desktop | uploads]" >&2; exit 2 ;;
esac
