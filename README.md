<p align="center">
  <img src="assets/PixelPlayer.svg" alt="PixelPlayer" width="320">
</p>

<p align="center">
  <strong>Local-first music player for Android.</strong><br>
  Offline by default, self-hosted when you want it.
</p>

<p align="center">
  <a href="#install"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/m3/btn-download-dark.svg"><source media="(prefers-color-scheme: light)" srcset="assets/m3/btn-download-light.svg"><img src="assets/m3/btn-download-dark.svg" alt="Download" height="42"></picture></a>&#8202;<a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/PixelPlayerHQ/PixelPlayer"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/m3/btn-obtainium-dark.svg"><source media="(prefers-color-scheme: light)" srcset="assets/m3/btn-obtainium-light.svg"><img src="assets/m3/btn-obtainium-dark.svg" alt="Obtainium" height="42"></picture></a>&#8202;<a href="CHANGELOG.md"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/m3/btn-changelog-dark.svg"><source media="(prefers-color-scheme: light)" srcset="assets/m3/btn-changelog-light.svg"><img src="assets/m3/btn-changelog-dark.svg" alt="Changelog" height="42"></picture></a>&#8202;<a href="https://github.com/sponsors/lostf1sh"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/m3/btn-sponsor-dark.svg"><source media="(prefers-color-scheme: light)" srcset="assets/m3/btn-sponsor-light.svg"><img src="assets/m3/btn-sponsor-dark.svg" alt="Sponsor" height="42"></picture></a>
</p>

<p align="center">
  <a href="https://github.com/PixelPlayerHQ/PixelPlayer/releases"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/m3/chip-release-dark.svg"><source media="(prefers-color-scheme: light)" srcset="assets/m3/chip-release-light.svg"><img src="assets/m3/chip-release-dark.svg" alt="1.0.0 Alpha" height="30"></picture></a><a href="#install"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/m3/chip-android-dark.svg"><source media="(prefers-color-scheme: light)" srcset="assets/m3/chip-android-light.svg"><img src="assets/m3/chip-android-dark.svg" alt="Android 11+" height="30"></picture></a><a href="LICENSE"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/m3/chip-license-dark.svg"><source media="(prefers-color-scheme: light)" srcset="assets/m3/chip-license-light.svg"><img src="assets/m3/chip-license-dark.svg" alt="GPL-3.0-or-later" height="30"></picture></a><a href="#network--privacy"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/m3/chip-foss-dark.svg"><source media="(prefers-color-scheme: light)" srcset="assets/m3/chip-foss-light.svg"><img src="assets/m3/chip-foss-dark.svg" alt="Play Services-free" height="30"></picture></a>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/hero-dark.webp">
    <source media="(prefers-color-scheme: light)" srcset="assets/hero-light.webp">
    <img src="assets/hero-dark.webp" alt="PixelPlayer screens: Home, Now Playing, Synced lyrics, and Library albums" width="100%">
  </picture>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/m3/wave-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="assets/m3/wave-light.svg">
    <img src="assets/m3/wave-dark.svg" alt="" width="100%">
  </picture>
</p>

PixelPlayer (`com.pixel.player`) is a single FOSS edition with no ads, analytics, Firebase, or Google Play Services. It plays local music offline and connects to your Navidrome, Subsonic, or Jellyfin server only when you sign in, and to YouTube Music only if you turn on that beta.

## Install

> [!IMPORTANT]
> PixelPlayer 1.0.0 is in alpha. Download the newest `1.0.0-alpha` from the [releases page](https://github.com/PixelPlayerHQ/PixelPlayer/releases), not the release GitHub marks as **Latest** (`0.7.5-beta`, an older build with a different application ID).

<p align="center">
  <a href="https://github.com/PixelPlayerHQ/PixelPlayer/releases"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/m3/apk-arm64-dark.svg"><source media="(prefers-color-scheme: light)" srcset="assets/m3/apk-arm64-light.svg"><img src="assets/m3/apk-arm64-dark.svg" alt="Download arm64-v8a APK (Recommended)" width="49%"></picture></a>&#8202;<a href="https://github.com/PixelPlayerHQ/PixelPlayer/releases"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/m3/apk-arm32-dark.svg"><source media="(prefers-color-scheme: light)" srcset="assets/m3/apk-arm32-light.svg"><img src="assets/m3/apk-arm32-dark.svg" alt="Download armeabi-v7a APK" width="49%"></picture></a>
</p>

<p align="center">
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/PixelPlayerHQ/PixelPlayer"><picture><source media="(prefers-color-scheme: dark)" srcset="assets/m3/obtainium-card-dark.svg"><source media="(prefers-color-scheme: light)" srcset="assets/m3/obtainium-card-light.svg"><img src="assets/m3/obtainium-card-dark.svg" alt="Add PixelPlayer to Obtainium" width="100%"></picture></a>
</p>

In-app updates are available under **Settings → Updates** (Stable or Alpha; automatic daily checks are off by default). Until 1.0.0 ships, alpha database changes can require clearing app data—export a backup in **Settings → Backup & Restore** before updating and check the [changelog](CHANGELOG.md).

<details>
<summary>Moving from PixelPlayerOSS</summary>

PixelPlayer continues PixelPlayerOSS under `com.pixel.player`, so both apps can stay installed side by side while you migrate:

1. In PixelPlayerOSS, open **Settings → Backup & Restore → Export Backup**, save the `.pxpl` file outside the app, and note your password if you encrypted it.
2. Install PixelPlayer and import the backup during setup or via **Settings → Backup & Restore → Import Backup**.
3. Wait for the library scan to finish, verify your playlists, favorites, and listening history, then sign back into your servers and re-download any offline tracks.

Keep PixelPlayerOSS and the backup until you have verified everything.

</details>

## What's inside

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/m3/features-deck-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="assets/m3/features-deck-light.svg">
    <img src="assets/m3/features-deck-dark.svg" alt="PixelPlayer highlights: Gapless & CUE, ARM64 NEON DSP, Your Own Server, Synced Lyrics, Expressive UI, Offline & FOSS" width="100%">
  </picture>
</p>

- **Playback:** Media3 engine with gapless playback, crossfade, custom play/pause fades and transitions, skip silence, A-B repeat, CUE sheets, embedded chapters, EBU R128 loudness analysis, and a sleep timer (Quick Settings tile and Android 16 Live Update). Supports MP3, FLAC, ALAC, AAC, Opus, OGG, WAV, and MIDI, with FFmpeg decoding for additional formats.
- **Audio & EQ:** 10-band equalizer with per-playlist presets, up to 16-band parametric EQ, ~8,800 AutoEq headphone profiles, crossfeed, night mode compressor, and rhythm haptics (Android 12+), backed by a native ARM64 NEON C++ DSP.
- **Library & Mixes:** Songs, albums, artists, genres, folders, favorites, and playlists (M3U and Exportify CSV import). Built-in tag and cover-art editor with on-demand MusicBrainz matching, audio bookmarks, listening stats with monthly and yearly recaps, Daily Mix, Your Mix, and offline Smart Mix generation.
- **Self-hosted & Radio:** Multi-server Navidrome and Subsonic-compatible servers (gonic, LMS, Nextcloud Music, Airsonic) plus Jellyfin, with two-way favorites and playlist sync, streaming quality controls, offline downloads, and live internet radio via Radio Browser.
- **YouTube Music (beta):** Search and stream without an account. Songs you have on the device play from your own files, stations grow out of your listening history, and albums you have a part of can be completed. An optional, read-only sign-in adds your playlists, likes and recommendations. Off by default, and not affiliated with YouTube.
- **Lyrics:** Embedded tags, `.lrc` and TTML word-by-word sync, server lyrics, built-in lyrics editor, optional LRCLIB lookup, and shareable lyric image cards.
- **Interface:** Jetpack Compose and Material 3 Expressive UI with cover-art color extraction, theme presets, AMOLED mode, full-screen visualizer, tablet and foldable layouts, alternate app icons, and Glance widgets (player, pill, and live lyrics).
- **Backup & Automation:** Plain or encrypted `.pxpl` backups for playlists, favorites, lyrics, stats, and settings, plus opt-in broadcast intents for Tasker, Automate, and MacroDroid ([docs/automation.md](docs/automation.md)).

## Network & privacy

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/m3/privacy-bar-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="assets/m3/privacy-bar-light.svg">
    <img src="assets/m3/privacy-bar-dark.svg" alt="Zero ads or trackers, no Play Services, 100% opt-in network" width="100%">
  </picture>
</p>

LRCLIB and Deezer can be toggled during setup or under **Settings → Music Management → Optional online services**. See [PRIVACY.md](PRIVACY.md) for details.

| Service | Purpose | When it connects |
| --- | --- | --- |
| Navidrome / Subsonic, Jellyfin | Library sync, streaming, two-way likes/playlists, offline downloads | Only after you sign in |
| YouTube Music (beta) | Search, streaming, stations, covers, downloads; your library if you sign in | Off by default |
| ListenBrainz | Scrobbling (`listenbrainz.org` or a custom server such as Maloja) | Only after you add your token |
| LRCLIB | Online lyrics lookup | Off by default |
| Deezer | Missing artist artwork | Off by default |
| MusicBrainz | Tag and identifier lookup | Only when you run a lookup on a track |
| Radio Browser | Live internet radio stations | Only when you open Radio |
| GitHub Releases | Update checks and APK downloads | When you open Updates or check (daily checks are opt-in) |
| Kuromoji IPADIC (Maven Central) | SHA-256-verified Japanese lyrics romanization dictionary (falls back to Android ICU offline) | Once, on an unmetered network, when first needed |

## Android Auto

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/m3/android-auto-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="assets/m3/android-auto-light.svg">
    <img src="assets/m3/android-auto-dark.svg" alt="Android Auto support without Play Services" width="100%">
  </picture>
</p>

Because Android Auto hides media apps not installed from Google Play, allow unknown sources first:

1. Open Android Auto settings and tap **Version** ten times to unlock developer settings.
2. Open the overflow menu → **Developer settings**, then enable **Unknown sources**.

On GrapheneOS, install Android Auto from the GrapheneOS App Store first and grant its permissions under **Settings → Apps → Sandboxed Google Play → Android Auto**.

Library browsing and search are restricted to Android Auto, Android Automotive media apps, trusted system controllers (such as Bluetooth), and PixelPlayer itself; other apps only have access to standard playback controls.

## Build

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/m3/stack-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="assets/m3/stack-light.svg">
    <img src="assets/m3/stack-dark.svg" alt="Built with Kotlin 2.5, Jetpack Compose, Material 3 Expressive, Media3, Room, Hilt, and C++ ARM64 NEON" width="100%">
  </picture>
</p>

Requires **JDK 21** (`JAVA_HOME`), **Android SDK 37.1** (`targetSdk 37`, `minSdk 30`), **NDK `27.2.12479018`**, and **CMake `3.22.1`**.

```sh
git clone https://github.com/PixelPlayerHQ/PixelPlayer.git
cd PixelPlayer
./gradlew :app:assembleDebug -Ppixelplayer.enableAbiSplits=false
```

The APK is written to `app/build/outputs/apk/debug/`.

<details>
<summary>Release APK, tests, and baseline profile</summary>

```sh
# Unsigned universal release APK
./gradlew :app:assembleRelease -Ppixelplayer.enableAbiSplits=false -Ppixelplayer.disableReleaseSigning=true

# JVM unit tests
./gradlew :app:testDebugUnitTest

# Baseline profile (requires a connected Android 13+ device or emulator)
./gradlew :app:generateReleaseBaselineProfile -Ppixelplayer.enableAbiSplits=false -Ppixelplayer.disableReleaseSigning=true
```

</details>

## Contributing

Bug reports, ideas, and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) for checks and conventions, and [app/performance_analysis.md](app/performance_analysis.md) before changing UI, Compose, or playback code.

- Security disclosures: [SECURITY.md](SECURITY.md)
- Release process: [docs/RELEASE.md](docs/RELEASE.md)
- Changelog: [CHANGELOG.md](CHANGELOG.md)

You can support development through [GitHub Sponsors](https://github.com/sponsors/lostf1sh).

## License

Copyright (C) 2026 Theo Vilardo

Licensed under the [GNU General Public License v3.0 or later](LICENSE) (`GPL-3.0-or-later`), without warranty. Releases prior to the PixelPlayerOSS import retain their original licenses. Bundled third-party components, including `org.jellyfin.media3:media3-ffmpeg-decoder` (GPL-3.0), are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="assets/m3/wave-dark.svg">
    <source media="(prefers-color-scheme: light)" srcset="assets/m3/wave-light.svg">
    <img src="assets/m3/wave-dark.svg" alt="" width="100%">
  </picture>
</p>

<p align="center">
  Maintained by <a href="https://github.com/lostf1sh">lostf1sh</a> · Logo by <a href="https://github.com/NPSummers">Aureal</a>
</p>
