# PixelPlayerOSS handoff

The new `com.pixel.player` build is distributed through [GitHub Releases](https://github.com/PixelPlayerHQ/PixelPlayer/releases), not the old F-Droid listing. The [original repository](https://github.com/PixelPlayerHQ/PixelPlayerOSS) and its existing package `com.lostf1sh.pixelplayeross` are the source of the last migration update.

1. Verify the [move instructions](../README.md#moving-from-pixelplayeross) and the signed download before telling users to migrate. Keep the existing F-Droid and Alpha channels working for the last OSS build.
2. Prepare the last OSS release from the OSS repository, not from this repository. Keep the original package and OSS Alpha key. Check [the F-Droid recipe](https://gitlab.com/fdroid/fdroiddata/-/blob/master/metadata/com.lostf1sh.pixelplayeross.yml) and confirm the last update reaches the [listing](https://f-droid.org/packages/com.lostf1sh.pixelplayeross/).
3. Confirm an upgrade shows the notice once, Settings → Updates always contains the guide, and backup export works. Keep the old app until the user has verified the restore. Private server downloads are not included.
4. Coordinate the end of automatic builds with F-Droid. Review outstanding issues and PRs, point contributors at PixelPlayer, then archive PixelPlayerOSS only when ready. Do not redirect the old package recipe to the new app.

## Asset Licenses

General third-party notices are tracked in `THIRD_PARTY_NOTICES.md`; a short copy is also bundled at `app/src/main/assets/licenses/THIRD_PARTY_NOTICES.md`.

The dependency license review table is tracked in `docs/DEPENDENCY_LICENSES.md`.

| Asset | Source | License evidence |
| --- | --- | --- |
| `app/src/main/res/font/gflex_variable.ttf` | Google Sans Flex, `https://fonts.google.com/specimen/Google+Sans+Flex/license?preview.script=Latn` | Google Fonts license page declares SIL Open Font License 1.1; OFL text is included at `app/src/main/assets/licenses/texts/OFL-1.1.txt`. |
| `app/src/main/res/font/genre_variable.ttf` | Roboto Flex, `https://github.com/googlefonts/roboto-flex` | SIL Open Font License 1.1 text is included at `app/src/main/assets/licenses/texts/OFL-1.1.txt`. |

## Native And Binary Maven Artifacts

These artifacts can produce native `.so` files in the APK. Keep the source/license trail current when versions change.

The project source is GPL-3.0-licensed. Release APKs also include `org.jellyfin.media3:media3-ffmpeg-decoder`, whose Maven POM declares GPL-3.0 — consistent with the source license. Preserve the source/license trail below.

| Artifact | Native library seen in APK | License/source evidence |
| --- | --- | --- |
| `org.jellyfin.media3:media3-ffmpeg-decoder:1.9.0+1` | `libffmpegJNI.so` | Maven POM declares GPL-3.0 and SCM `https://github.com/jellyfin/jellyfin-androidx-media`. |
| `io.github.kyant0:taglib:1.0.6` | `libtaglib.so` | Maven POM declares Apache-2.0 and SCM `https://github.com/Kyant0/taglib`. |
| `androidx.graphics:graphics-shapes:1.1.0` | `libandroidx.graphics.path.so` | Google Maven POM declares Apache-2.0 and SCM `https://android.googlesource.com/platform/frameworks/support`. |

## JitPack Dependencies

`settings.gradle.kts` allows JitPack only for these groups:

| Group | Why it is allowed | License/source evidence |
| --- | --- | --- |
| `com.github.racra` | Direct dependency `libs.smooth.corner.rect.android.compose`. | POM and upstream repository declare MIT License: `https://github.com/racra/smooth-corner-rect-android-compose`. |
| `com.github.philburk` | Transitive dependency `com.github.philburk:jsyn` required by `androidx.media3:media3-exoplayer-midi`. | POM declares Apache-2.0 and SCM `https://github.com/philburk/jsyn`. |
