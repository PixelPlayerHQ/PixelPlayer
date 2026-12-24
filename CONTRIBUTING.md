# Contributing to PixelPlayer

Thanks for your interest in improving PixelPlayer! This guide covers the
conventions that aren't obvious from the code alone. Target `master`. There is one
public FOSS edition, with no proprietary SDKs. Keep `com.pixel.player` as the
release application ID and the Kotlin namespace.

## Getting started

```sh
git clone https://github.com/PixelPlayerHQ/PixelPlayer.git
cd PixelPlayer

# Universal debug APK for local installation
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:assembleDebug -Ppixelplayer.enableAbiSplits=false
```

Requirements: **JDK 21**, Android **compile SDK 37.1, target SDK 37**, min SDK 30 (Android 11+).
Kotlin code style is `official`.

## Local checks before opening a PR

Please run these and include the results in your PR description:

```sh
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:compileDebugKotlin
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:lintDebug
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:testDebugUnitTest
```

Run a single test class/method:

```sh
JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew :app:testDebugUnitTest \
  --tests "com.pixel.player.SomeTestClass.someMethod"
```

> Unit tests use **JUnit Jupiter** (`useJUnitPlatform()`), not JUnit 4 — use
> `org.junit.jupiter.api.Test`, not `org.junit.Test`.

## Conventions that matter

These are easy to get wrong and will come up in review:

- **Slice `PlayerUiState`, never collect the whole thing.** It holds about 40
  fields for the queue, search, sorting and folders, so a screen that collects
  all of them recomposes for changes it doesn't show. Map to a small slice +
  `distinctUntilChanged()`. The reference pattern
  is `PlayerUiSheetSliceV2` in `UnifiedPlayerSheetV2`. See
  [app/performance_analysis.md](app/performance_analysis.md) before touching list
  rendering, animations, or `PlayerUiState`.
- **Prefer `ImmutableList<T>` over `List<T>` in `@Composable` params** for
  strong-skipping (`kotlinx.collections.immutable`). But `.toImmutableList()` is
  `O(n)` — don't call it on every recomposition. New widely-used domain models go
  in `app/compose_stability.conf`.
- **Navigate with `navController.navigateSafely(...)`** (from
  `NavControllerExtensions.kt`), never `navController.navigate(...)` directly — it
  does nothing until the current page has started, so rapid taps don't open a
  page twice.
- **Log with Timber, not `android.util.Log`.** Debug builds plant a `DebugTree`;
  release uses `ReleaseTree` (WARN/ERROR/WTF only). Raw `Log.x` bypasses the
  release filter.
- **The Room schema stays at version 1 until 1.0.0 is released.** Until then,
  change the entities in place, without a migration, and commit the regenerated
  schema in `app/schemas`. Clear the app data on test devices after such a change.
  After the release, schema changes require a migration. Destructive migration is
  only allowed in debug builds.
- **`@Singleton` is already the dominant scope** — be cautious about adding more
  (flagged as a low-end memory risk in the perf audit). Prefer `@ViewModelScoped`
  for single-consumer state.
- Keep user-facing strings in `res/values/strings*.xml` (`stringResource(...)`),
  not hardcoded in Composables.

## Pull requests

- Keep changes focused; one logical change per PR.
- Describe what changed and why, and include build/test results.
- Do **not** add a `Co-Authored-By:` trailer to commits or PR bodies.

## Reporting bugs

Open an issue using the bug-report template. Please include your app version,
device/Android version, and which music source (local / Navidrome / Jellyfin) is
involved.
