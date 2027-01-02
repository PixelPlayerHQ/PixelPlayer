# PixelPlayer for desktop (spike)

A trial, macOS first, then Windows 11 and Linux. It answers one question: can PixelPlayer be a desktop app that is as light as a native one? It is a separate Gradle build. The Android app doesn't know about it.

```sh
cd desktop
native/build.sh                            # FFmpeg (audio only) and the engine, once
./gradlew run                              # JVM, for development
./gradlew createGraalvmNativeDistributable # the real app, in build/compose/binaries/main/graalvm-app
./gradlew packageGraalvmNativeDistributionForCurrentOS # what people get, in build/compose/binaries/main/graalvm-*
```

Each system builds only for itself, and all need JDK 25:

| | Runs on | Packages | Needs for the build |
|---|---|---|---|
| macOS | Apple silicon | `.dmg` | The Xcode command line tools |
| Windows | 11, x64 | An installer for one person, and a portable `.zip` | Visual Studio with C++, LLVM, and MSYS2 with make, nasm and diffutils. `native/build.sh` starts in Git Bash |
| Linux | x64 with glibc 2.35 (Ubuntu 22.04) or newer and GTK 3, on Wayland and X11 | AppImage | clang, nasm, patchelf and the headers of libpulse, GLib and libcurl |

`.github/workflows/desktop.yml` builds, tests and packages all three on the machines of GitHub, and names every package that a fresh Ubuntu or Windows needs. It also walks through the packaged app on Windows, X11 and Wayland with `tools/tour.sh` and keeps a picture of every screen.

## Decisions

- **Kotlin and Compose, compiled to a native image.** SimpMusic, the largest Kotlin music player, moved its desktop app from Compose on the JVM to Rust: [1.5 GB of memory with a song playing became about 200 MB](https://github.com/maxrave-dev/SimpMusic#desktop-app). [Nucleus measured](https://nucleusframework.dev/en/docs/performance/benchmarks) the same Compose app at 616-695 MB on the JVM and 269-326 MB as a GraalVM native image, next to 268 MB for SwiftUI. So the JVM is only for development.
- **Nucleus instead of AWT** for the window, its buttons, Now Playing and media keys (SMTC on Windows, MPRIS on Linux). It stops drawing when the window is hidden.
- **Our own engine in C++**: FFmpeg decodes, our mixer does gapless, crossfade, ReplayGain and the equalizer, miniaudio plays. One libmpv can't crossfade and has no hook for our equalizer, GStreamer is heavy, and the Rust decoders lack Opus.
- **On macOS the window server moves the seek bar.** A window that draws with Metal holds at least 136 MB of the graphics driver until a second after its last frame (on an M5 Max), even if all it draws is a wave. So while a song plays the window draws nothing, and Core Animation layers show the seek bar and the time (`ui/components/SystemLayers.kt`).
- **A song on a server is a file that is still being written.** The system's own network stack (NSURLSession, WinHTTP or libcurl: its certificates, proxies and VPNs, and no TLS of our own) copies it to the disk while FFmpeg reads the same file on a thread per song. What the decoder waits for is asked for first, and a lost connection goes on where it broke off. FFmpeg's own HTTPS knows neither the proxies nor a cache, and would block the engine. `native/build.sh stress thread` also plays from a bad server.
- **Nothing is sent without being asked for.** Looking for missing lyrics at [LRCLIB](https://lrclib.net) is off until somebody switches it on in the settings, because the server learns the names of the songs. A search by hand sends the words in its field. What is found stays in the data folder of the app, in `lyrics`.
- **Shared code is compiled from the Android source tree** (`sharedSources` in `build.gradle.kts`), not copied.

## Three systems

- `Host.kt` holds what the systems do differently: the data folder, hidden files, the file manager, names and paths. The engine hides the rest behind the same JNI functions. What only a Mac has (menu bar, Dock menu, `SystemLayers`, `graphics.mm`) is never called elsewhere.
- Data is in `~/Library/Application Support/com.pixel.player.desktop`, `%LOCALAPPDATA%\PixelPlayer` or `$XDG_DATA_HOME/pixelplayer` (`~/.local/share/pixelplayer`). `PIXELPLAYER_HOME` names another folder.
- Paths have slashes everywhere in the app, also on Windows. Only what people read or other programs get has backslashes.
- Without a menu bar, the header has a main menu (F10), and its shortcuts work with Ctrl. `design/PLATFORMS.md` has the whole list.
- The buttons of the window come from Nucleus, which draws them for Windows 11, GNOME and KDE and puts them where the desktop has them. So their glyphs, sizes and hover colors are those of Nucleus and not of `PLATFORMS.md`. Snap Layouts, resizing, shadows and rounded corners are its work too.
- Not done of `PLATFORMS.md`: the colors of high contrast themes, scroll bars that always show, and separate words for Windows and Linux. Both say "This PC", "Show in folder" and "Quit".
- Outside of macOS every step of the seek bar is a frame of the window, of which only the bar is drawn. Its wave runs for six seconds after the pointer moved or a key was pressed. Then it lies still, and four times a second the thumb goes on. A minimized window draws nothing.

## Servers

Navidrome and other Subsonic servers, and Jellyfin. Each one is a source of its own beside this computer, with its songs, favorites, playlists and queue. What was read stays in the index, so it can be browsed offline.

- Passwords (Subsonic) and tokens (Jellyfin) are only in the login keychain, the Windows Credential Manager or the Secret Service of the Linux desktop. Without a Secret Service, such as GNOME Keyring or KWallet, a server can't be added. On macOS, a build with an ad-hoc signature is a new program to macOS each time, which may then ask before it gives them out.
- Songs are loaded as they are on the server. The last 4 GB that were played are kept, and everything that was downloaded, in `songs` in the data folder.
- A song, heart or playlist only goes here when the server has listed everything, by its own count. Another account on the same entry begins with nothing of the one before.
- Hearts and plays go back to the server, later if it does not answer. Its playlists can be played here but not changed.
- `./gradlew run` reaches no server by name over `http://`: macOS allows that by the Info.plist of the app, and the JVM has none. Numeric addresses and `https://` work.

## Languages

The 16 languages of the Android app. The app follows the system until somebody picks one in the settings. Each is a Kotlin class in `ui/language` that overrides the English texts of `ui/Strings.kt`, so a text without a translation stays English. Only the chosen one is loaded.

- A new text goes into `Strings.kt`, with its translations into the classes. `LanguageTest` names what is missing. One that names a Mac, Finder or the keychain has a second version for the others (`…OnMac`, `…Elsewhere`).
- `localNetworkUse` in `build.gradle.kts` has to list every language, or the dialogs of macOS stay English.
- Arabic mirrors the window. Songs still run from left to right: the seek bar, the transport buttons and the equalizer keep their direction.
- `./gradlew preview --args="build/preview songs@tr@900x600@windows"` draws a screen in a language, and as on another system.

## Limits

Measured on macOS. The trial fails if the native app can't keep these with a real library:

| | Limit | Measured in the real window |
|---|---|---|
| Memory (physical footprint), a song playing, 30 s after two minutes of use | 150 MB | 84 MB at 1280x820, 130 MB at 2056x1290 |
| Its peak in those two minutes | 300 MB | 392 MB and 521 MB |
| CPU, paused or stopped | 0 % | 0.0 % |
| CPU, playing, window hidden | 2 % of one core | 0.7 % |
| CPU, playing, window visible | 10 % of one core | 0.6-0.8 %, and 13 % while the pointer rests on the seek bar |
| Start to first frame | 250 ms | 214 ms without a Dock icon, about 240 ms with one, 800-1100 ms at the first launch of a new build |
| App size | 120 MB | 95 MB |
| Scrolling songs and albums at 120 Hz | 95 % of the frames within 8.3 ms | 95 % do, 2-4 % come one refresh late |

M5 Max, 926 songs, points at two pixels each, 2 January 2027, from `tools/measure.sh`. What is behind the numbers:

- While a window draws, the graphics driver holds 136 MB for render passes, whatever they draw, until a second after the last one. A blit encoder takes another 105 MB, so there is none: `native/src/macos/graphics.mm` makes render passes of Skia's uploads. That file also keeps two drawables instead of three and, at rest, only the one on the screen. It changes methods of Metal at run time, because neither Skia nor Nucleus has a setting for this. `native/build.sh uploads` checks on any Mac that the pixels are the same.
- In a window of 2056x1290 two drawables are 84 MB. With the driver and the 55 MB of the app that makes 275 MB before the first cover, so 300 MB is out of reach there. Layers with transparency cost as much as the area they cover, in every frame: no page, list or window may fade with `alpha`. Draw the colour of the ground over it, or use `CompositingStrategy.ModulateAlpha`.
- `MallocSpaceEfficient=1` hides memory: pages that were freed once don't count, even when they are used again. Dirty and swapped memory together is 35-40 MB more than the footprint. `tools/measure.sh` prints both.
- The first launch of a build waits for macOS, which asks Apple about a program without a notarized signature.

## Measuring

```sh
tools/measure.sh                            # two minutes of use in the real window, in two sizes
perf/build.sh                               # a harness that draws the same content without a window:
./gradlew -Pperf createGraalvmNativeDistributable
perf/run.sh /tmp/index scan=$HOME/Music     # once, songs are only read
perf/run.sh /tmp/index play wait=8 measure=songs scroll=5 wait=8 measure=after now wait=8 measure=now
```

The steps are described in `Trial.kt` and `perf/kotlin/.../Perf.kt`. `PIXELPLAYER_TRACE=1` prints when the start of the app got where. `-Psymbols` gives the functions in the native image names for Instruments. Attach it by process id: with `--launch` it may start another copy with the same bundle id.

With synced lyrics on screen every new line is drawn by the window, which brings back the memory of the driver for about a second.
