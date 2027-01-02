# PixelPlayer for desktop (spike)

A trial, macOS first. It answers one question: can PixelPlayer be a desktop app that is as light as a native one? It is a separate Gradle build. The Android app doesn't know about it.

```sh
cd desktop
native/build.sh                            # FFmpeg (audio only) and the engine, once
./gradlew run                              # JVM, for development
./gradlew createGraalvmNativeDistributable # the real app, in build/compose/binaries/main/graalvm-app
```

Needs macOS on Apple silicon, the Xcode command line tools, CMake and JDK 25.

## Decisions

- **Kotlin and Compose, compiled to a native image.** SimpMusic, the largest Kotlin music player, moved its desktop app from Compose on the JVM to Rust: [1.5 GB of memory with a song playing became about 200 MB](https://github.com/maxrave-dev/SimpMusic#desktop-app). [Nucleus measured](https://nucleusframework.dev/en/docs/performance/benchmarks) the same Compose app at 616-695 MB on the JVM and 269-326 MB as a GraalVM native image, next to 268 MB for SwiftUI. So the JVM is only for development.
- **Nucleus instead of AWT** for the window, the traffic lights, Now Playing and media keys. It stops drawing when the window is hidden.
- **Our own engine in C++**: FFmpeg decodes, our mixer does gapless, crossfade, ReplayGain and the equalizer, miniaudio plays. One libmpv can't crossfade and has no hook for our equalizer, GStreamer is heavy, and the Rust decoders lack Opus.
- **Shared code is compiled from the Android source tree** (`sharedSources` in `build.gradle.kts`), not copied.

## Limits

The trial fails if the native app can't keep these with a real library:

| | Limit |
|---|---|
| Memory (physical footprint), playing, after scrolling the library | 250 MB |
| CPU, paused or stopped | 0 % |
| CPU, playing, window hidden | 2 % of one core |
| CPU, playing, window visible | 10 % of one core |
| Start to first frame | 500 ms |
| App size | 120 MB |
| Scrolling the song list | no frame over 16.7 ms, 95 % under 8.3 ms |
