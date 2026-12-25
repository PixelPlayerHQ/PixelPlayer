# Releasing PixelPlayer

The public app is one FOSS build (`com.pixel.player`). Both channels are signed with the same dedicated key. Do not use the Play, F-Droid, OSS Alpha or pull-request signing keys. The signing key is a long-lived identity: keep an offline backup.

## One-time setup

1. Confirm that the package name can be registered to this signing certificate in Android Developer Console.
2. In PixelPlayer's GitHub **release** environment, limit deployments to `master`. Configure secrets `RELEASE_KEYSTORE_B64` (base64 of the signing keystore), `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, and `RELEASE_KEY_PASSWORD`. Set environment variable `RELEASE_CERT_SHA256` to the expected signing certificate SHA-256 digest, with or without colons.
3. Leave the repository variable `PUBLISH_ALPHAS` unset until the first public build is ready. Setting it to `true` enables prereleases on code pushes to `master`. PR and nightly artifacts are for test devices only and never use the release key.

## Publish

- Set the upcoming stable `APP_VERSION_NAME` in `gradle.properties` to a new `X.Y.Z` and increase `APP_VERSION_CODE` by 100000 per stable cycle. The code must be a multiple of 100000. Keep the same values throughout an alpha cycle. Update the changelog and privacy policy as appropriate.
- Run the checks below on the intended commit. Check the Android package, backup restore and both ABIs. Only publish after review.
- Run **PixelPlayer release** on `master` and explicitly select **alpha** or **stable**. Stable is never published by pushing a branch. The workflow creates the tag at the exact checked-out commit; do not pre-create the tag. If a stable tag exists, automatic alphas pause until the next version is opened.
- Stable uses `vX.Y.Z` and the configured code. Alpha uses `vX.Y.Z-alpha.N` with code `APP_VERSION_CODE - 100000 + N`, where N is the workflow run number (1–99999). Every alpha in a cycle is newer than the previous stable and older than the next stable. Keep the same workflow identity.
- The job builds unsigned APKs, signs them outside Gradle and verifies the certificate, package, version, version code and ABI before publishing. Missing signing settings or a certificate mismatch stop publication. Verify that the GitHub release includes both `PixelPlayer-<version>-<code>-<abi>.apk` files and `PixelPlayer-<version>-mapping.txt.gz`.
- The in-app updater uses GitHub's latest release for Stable and scans prereleases for Alpha. It selects by native ABI and never downgrades. Confirm a signed alpha can upgrade in place to the next stable, the release-notes prompt appears once, and the library remains intact.

## Before retiring PixelPlayerOSS

Keep the two histories in the import merge commit; do not squash or rebase that merge. The previous PixelPlayer tags retain their original licenses. Verify the migration instructions and package download in this repository before shipping the last OSS build. See [the handoff checklist](FDROID.md).

## Required Local Checks

Run these before tagging:

```sh
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:compileDebugKotlin
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:lintDebug
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:testDebugUnitTest
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:assembleRelease -Ppixelplayer.enableAbiSplits=false -Ppixelplayer.disableReleaseSigning=true
```

In `app/build/outputs/mapping/release/mapping.txt`, every class that extends `GlanceAppWidget` must map to its own name (`com.pixel.player.ui.glancewidget.BarWidget4x1 -> com.pixel.player.ui.glancewidget.BarWidget4x1:`), and `usage.txt` next to it must not list the constructor of `PlayerControlActionCallback`. Placed widgets break otherwise.

For split APK artifacts, use:

```sh
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:assembleRelease -Ppixelplayer.enableAbiSplits=true
```

Local builds use an untracked `keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) if provided. Never commit this file or a keystore. Local unsigned verification builds must not be published.

## Device Smoke Test

Install the release candidate and verify:

1. First launch and setup complete.
2. Local library scan finds music.
3. Playback starts, pauses, resumes, skips, and survives backgrounding.
4. Full player opens and closes smoothly.
5. Every home screen widget keeps its own layout, and its controls still reach the playback service.
6. Navidrome and Jellyfin login screens open.
7. Backup export flow creates a file.

8. Export a password-protected and a plain backup from PixelPlayerOSS. Restore each onto a fresh PixelPlayer installation and compare playlists, favorites, settings and listening history after scanning. Check that the apps coexist and removing the old one is not required.

## Retracing crash reports

Use the mapping for the exact release. For nightly builds request the short SHA and use the matching workflow mapping artifact.

```sh
gunzip -c "PixelPlayer-$VERSION-mapping.txt.gz" > mapping.txt
"$ANDROID_HOME/cmdline-tools/latest/bin/retrace" mapping.txt trace.txt
```
