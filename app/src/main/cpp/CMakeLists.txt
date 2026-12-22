cmake_minimum_required(VERSION 3.22.1)
project(pixelplayer_dsp LANGUAGES CXX)

add_library(pixelplayer_dsp SHARED equalizer_neon.cpp)

target_compile_features(pixelplayer_dsp PRIVATE cxx_std_17)
target_compile_options(pixelplayer_dsp PRIVATE
    -O3
    -fno-math-errno
    -fno-trapping-math
    -fvisibility=hidden
)

# 16 KB page-size alignment for Android 15+ / Android 17 devices.
target_link_options(pixelplayer_dsp PRIVATE -Wl,-z,max-page-size=16384)
