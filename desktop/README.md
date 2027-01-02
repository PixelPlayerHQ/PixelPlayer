# PixelPlayer for desktop (spike)

A trial, macOS first. It answers one question: can PixelPlayer be a desktop app that is as light as a native one? It is a separate Gradle build. The Android app doesn't know about it.

```sh
cd desktop
native/build.sh                            # FFmpeg (audio only) and the engine, once
./gradlew run                              # JVM, for development
./gradlew createGraalvmNativeDistributable # the real app, in build/compose/binaries/main/graalvm-app
```

Needs macOS on Apple silicon, the Xcode command line tools and JDK 25.

## Decisions

- **Kotlin and Compose, compiled to a native image.** SimpMusic, the largest Kotlin music player, moved its desktop app from Compose on the JVM to Rust: [1.5 GB of memory with a song playing became about 200 MB](https://github.com/maxrave-dev/SimpMusic#desktop-app). [Nucleus measured](https://nucleusframework.dev/en/docs/performance/benchmarks) the same Compose app at 616-695 MB on the JVM and 269-326 MB as a GraalVM native image, next to 268 MB for SwiftUI. So the JVM is only for development.
- **Nucleus instead of AWT** for the window, the traffic lights, Now Playing and media keys. It stops drawing when the window is hidden.
- **Our own engine in C++**: FFmpeg decodes, our mixer does gapless, crossfade, ReplayGain and the equalizer, miniaudio plays. One libmpv can't crossfade and has no hook for our equalizer, GStreamer is heavy, and the Rust decoders lack Opus.
- **The window server moves the seek bar.** A window that draws with Metal holds 140-250 MB of the graphics driver until a second after its last frame (on an M5 Max), even if all it draws is a wave. So while a song plays the window draws nothing, and Core Animation layers show the seek bar and the time (`ui/components/SystemLayers.kt`).
- **A song on a server is a file that is still being written.** The system's own network stack (NSURLSession: its certificates, proxies and VPNs, and no TLS of our own) copies it to the disk while FFmpeg reads the same file on a thread per song. What the decoder waits for is asked for first, and a lost connection goes on where it broke off. FFmpeg's own HTTPS knows neither the proxies nor a cache, and would block the engine. `native/build.sh stress thread` also plays from a bad server.
- **Nothing is sent without being asked for.** Looking for missing lyrics at [LRCLIB](https://lrclib.net) is off until somebody switches it on in the settings, because the server learns the names of the songs. A search by hand sends the words in its field. What is found stays in the data folder of the app, in `lyrics`.
- **Shared code is compiled from the Android source tree** (`sharedSources` in `build.gradle.kts`), not copied.

## Servers

Navidrome and other Subsonic servers, and Jellyfin. Each one is a source of its own beside This Mac, with its songs, favorites, playlists and queue. What was read stays in the index, so it can be browsed offline.

- Passwords (Subsonic) and tokens (Jellyfin) are only in the login keychain. A build with an ad-hoc signature is a new program to macOS each time, which may then ask before it gives them out.
- Songs are loaded as they are on the server. The last 4 GB that were played are kept, and everything that was downloaded, in `songs` in the data folder.
- Hearts and plays go back to the server, later if it does not answer. Its playlists can be played here but not changed.
- `./gradlew run` reaches no server by name over `http://`: macOS allows that by the Info.plist of the app, and the JVM has none. Numeric addresses and `https://` work.

## Languages

The 16 languages of the Android app. The app follows macOS until somebody picks one in the settings. Each is a Kotlin class in `ui/language` that overrides the English texts of `ui/Strings.kt`, so a text without a translation stays English. Only the chosen one is loaded.

- A new text goes into `Strings.kt`, with its translations into the classes. `LanguageTest` names what is missing.
- `localNetworkUse` in `build.gradle.kts` has to list every language, or the dialogs of macOS stay English.
- Arabic mirrors the window. Songs still run from left to right: the seek bar, the transport buttons and the equalizer keep their direction.
- `./gradlew preview --args="build/preview songs@tr@900x600"` draws a screen in a language.

## Limits

The trial fails if the native app can't keep these with a real library:

| | Limit | Measured in the real window |
|---|---|---|
| Memory (physical footprint), playing, after scrolling the library | 250 MB | 117 MB on songs, 185 MB after scrolling everything |
| CPU, paused or stopped | 0 % | 0 % paused |
| CPU, playing, window hidden | 2 % of one core | not measured |
| CPU, playing, window visible | 10 % of one core | 0.5-1.4 % |
| Start to first frame | 500 ms | 326 ms, but 650-810 ms at the first launch of a new build |
| App size | 120 MB | 88 MB |
| Scrolling the song list | no frame over 16.7 ms, 95 % under 8.3 ms | not measured in the window |

M5 Max, 926 songs, 2 January 2027. While the window draws, as in scrolling or at the start, memory goes up to about 500 MB and comes back within seconds. Part of the low numbers comes from `MallocSpaceEfficient=1`: freed pages no longer count, although macOS takes them back only when it needs them.

## Measuring

```sh
tools/measure.sh                            # the packaged app in its real window, about 90 seconds
perf/build.sh                               # a harness that draws the same content without a window:
./gradlew -Pperf createGraalvmNativeDistributable
perf/run.sh /tmp/index scan=$HOME/Music     # once, songs are only read
perf/run.sh /tmp/index play wait=8 measure=songs scroll=5 wait=8 measure=after now wait=8 measure=now
```

The steps are described in `Trial.kt` and `perf/kotlin/.../Perf.kt`. `PIXELPLAYER_TRACE=1` prints when the start of the app got where.

With synced lyrics on screen every new line is drawn by the window, which brings back the memory of the driver for about a second.
