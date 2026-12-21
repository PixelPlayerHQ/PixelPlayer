# PixelPlayer Performance Architecture & Audit Notes

This document summarizes the current performance architecture of PixelPlayer after the comprehensive optimization pass (`perf/comprehensive-optimization`) and serves as a reference before modifying rendering, animations, state collection, playback services, or Room schemas.

---

## 1. Compose Rendering, Graphics & Animation Guardrails

- **Offscreen compositing (`ScreenWrapper.kt`):** `CompositingStrategy.Offscreen` and dim overlays are gated to active transitions only (`transitionProgress > 0f`), avoiding unnecessary FBO/render-target allocation while idle.
- **Zero-allocation draw loops:** Canvas animations and custom shaders (`ShimmerBox`, `WavyMusicSlider`, `BubblesLine`, `SineWaveLine`, `WavyArcSlider`, `LyricsLoadingPlaceholder`, `MarqueeText`, `SettingHighlightModifier`, `ExpressiveScrollBar`, `MorphingPlayPauseIcon`, `NeuralMixDesign`) pre-allocate `Path` objects with `rewind()`, cache `Brush`/`Stroke`/`Outline` in `drawWithCache`, and defer animated values to `graphicsLayer` or layout/draw phases.
- **Unified transition in `EnhancedSongListItem`:** Selection and active-track styling share a single `updateTransition` with deferred scale reads (`selectionScale { ... }`) rather than parallel independent `animate*AsState` coroutines.
- **No per-item `AnimatedVisibility` / `BoxWithConstraints` in scrolling lists:** `QueuePlaylistSongItem`, `PlaylistGridItem`, `AlbumArtCollage`, and album/artist detail lists avoid per-row layout-thrashing wrappers and resting `shadowElevation`.
- **Top-bar scroll state:** Collapsible top bars derive collapse progress via `derivedStateOf` instead of `LaunchedEffect(topBarHeight)` state writes.
- **Visible-gated frame clocks:** Frame-rate animations (`WavySliderExpressive`, `NeuralMixDesign`) run `withFrameNanos` loops only when visible and active.
- **Stability configuration (`app/compose_stability.conf`):** Explicitly avoids marking mutable wrappers (such as `MutableStateFlow`) or overly broad mutable model wildcards as unconditionally stable.

---

## 2. State Management & Recomposition Isolation

- **Narrow state slices:** Screens observe dedicated, `.distinctUntilChanged()` slices instead of broad `PlayerUiState` or `StablePlayerState` objects:
  - Shared `PlaybackHighlightState` (`currentSongId`, `isPlaying`) hoisted to list level in `LibrarySongsTab`, `LibrarySongsAndFavoritesTabs`, `AlbumDetailScreen`, `PlaylistDetailScreen`, and `LibraryScreen` folders, read per row through `derivedStateOf` (zero per-row Flow collectors).
  - Dedicated `hasCurrentSongState` and `isBufferingState` flows on `PlayerViewModel`.
  - `UnifiedPlayerSheetV2` isolates `navController.currentBackStackEntryAsState()` inside `PlayerSheetPredictiveBackNavHost` and defers `miniAppearProgress` / predictive-back collapse reads to layout/draw phases.
  - `LyricsSheet` / `EmbeddedLyricsPane` combine 11 preference flows into one deduped `LyricsDisplayPrefs` flow and pass `currentPositionProvider: () -> Long` to `PlayerSeekBar`.
  - `QueueBottomSheet` / `EmbeddedQueuePane` avoid composition-phase side effects and backwards writes (`QueueKeySyncHolder` + `LaunchedEffect(isReordering)`), using incremental index maps during drag reorder.
  - `MainActivity` isolates theme preferences and navigation-bar chrome state from root recomposition; `LocalMaterialTheme` uses `compositionLocalOf`.
  - `AlbumDetailViewModel` observes the single album artist via `musicRepository.getArtistById(artistId)` instead of collecting the entire `artistsFlow`.
  - `MainViewModel.isLibraryEmpty` and `LibraryScreen.isLibraryContentEmpty` observe `songCountFlow` instead of materializing full song/album/artist lists.
  - `RecapViewModel` loads only played song IDs for the target year (`loadRecapSongIds` + `getSongsByIdsOnce`) instead of `getAllSongsOnce()`.

---

## 3. Cold Startup, Main-Thread Hygiene & Background Services

- **Deferred startup work (`PixelPlayerApplication`):** Non-critical coordinators (`SyncManager`, `M3uSyncCoordinator`, `UpdateCheckScheduler`, `AdvancedPerformanceDiagnosticsController`) start via `Handler(Looper.getMainLooper()).post`, and `WorkManager` / encrypted cloud & ListenBrainz repositories are injected lazily via `dagger.Lazy<...>` so cold launch avoids synchronous WorkManager SQLite and EncryptedSharedPreferences setup on the Main thread.
- **M3U auto-sync gating (`M3uSyncCoordinator`):** Only subscribes to `userPlaylistsFlow` when an export folder `treeUri` is configured.
- **Atomic playback queue snapshots (`UserPreferencesRepository`):** Persisted outside DataStore in `filesDir/playback_queue_snapshot.json` with shared cached decoding and legacy migration.
- **Off-Main I/O:** Lyrics imports, storage/permission checks, M3U I/O, shortcuts, crash log reads, widget broadcasts, and connectivity checks run off the Main thread. Kuromoji tokenizer uses a `SoftReference` so it can be reclaimed under memory pressure.
- **Playback engine & widgets:**
  - `TransitionController` cancels on pause, reschedules on seek/speed changes, sleeps with a single speed-scaled wall-clock delay instead of polling, and defers `engine.prepareNext` until 12s before transition.
  - `MusicService` checks installed Glance widget IDs on `Dispatchers.IO` before building `PlayerInfo` and writes the shared Glance DataStore once per update.
  - `MediaStoreObserver` observes `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI` only (not global `MediaStore.Files`).
  - `SyncWorker` uses `INCREMENTAL` periodic maintenance, skips unnecessary `forceAlbumArtRefresh` and `readAudioProperties` work, chunks LRC lookups by 900, and gates `MediaExtractor` with `finally { release() }`.
  - `CloudStreamProxy` bounds/prunes `urlCache` and stops asynchronously from `DualPlayerEngine.release()`.
  - `MappingPlayer` and `MediaItemBuilder` cache mapped `Timeline`, mapped `MediaItem`, exposed artwork URIs, and canonical cache/files roots.
  - `MashupViewModel` cleans up `Player.Listener` registrations and polls progress only while a deck is playing.

---

## 4. Images, Memory & Caching

- **Unified Coil pipeline:** Single `ImageLoader` with dedicated IO/Default dispatchers, lazy cloud fetchers, and `SmartImage` defaulting to `allowHardware = true` with explicit `targetSize` on thumbnail call sites.
- **Memory trimming (`PixelPlayerApplication.onTrimMemory`):** Properly distinguishes `TRIM_MEMORY_UI_HIDDEN` from running/background memory pressure levels and trims Coil, `ThemeStateHolder`, `ArtistImageRepository`, `MediaMetadataRetrieverPool`, Glance caches, and `LibraryStateHolder`.
- **Safe palette extraction (`ColorSchemeProcessor`, `CoilBitmapLoader`):** Uses `CachePolicy.READ_ONLY` and avoids redundant `Bitmap` copies while tracking bitmap ownership so Coil-cached bitmaps are never recycled.
- **Bounded remote artwork cache (`RemoteArtworkCache`):** Streams downloads with early 12-byte signature validation, a 20 MB per-file cap, throttled 100 MB LRU eviction, and cleanup wired into `ImageCacheManager`.

---

## 5. Room Database & Queries (Schema v7)

- **WAL & connection tuning (`PixelPlayerDatabase.onOpen`):** Configures `synchronous = NORMAL`, `temp_store = MEMORY`, `cache_size = -8000`, and `busy_timeout = 5000` via `db.query(...).close()`.
- **Schema v7 indexes (`MIGRATION_6_7`):** Drops 8 redundant indexes (including duplicate PK/leading-prefix indexes), adds 14 targeted indexes across `songs` (`album_art_uri_string`, `(source_type, album_id)`), `song_artist_cross_ref`, `favorites`, `audio_bookmarks`, `search_history`, `listenbrainz_pending_listens`, `song_engagements`, `offline_tracks`, `navidrome_songs`, and `jellyfin_songs`, and prunes orphaned `playlist_songs` rows.
- **Scoped triggers:** `trg_songs_fts_update` fires only when `title` or `artist_name` actually changes; favorite sync triggers guard updates with `AND is_favorite != ...` to avoid redundant writes and Room invalidations.
- **Lean projections & batching (`MusicDao`, `LocalPlaylistDao`, `MusicRepositoryImpl`, `ArtistImageRepository`):**
  - List/paging/search queries project `NULL AS lyrics` via `SONG_LIST_PROJECTION_QUALIFIED` to prevent `CursorWindow` bloat.
  - `searchSongsLimited` skips the full-table `LIKE` fallback whenever FTS already fills `limit`.
  - Bulk ID lookups/inserts (`getSongsByIds`, `insertArtists`) chunk safely below SQLite's bind-variable limit (`900`).
  - `PlaylistPreferencesRepository` reads/updates individual playlists via `getPlaylistWithSongsById` and transactional `deletePlaylistWithSongs` instead of loading the entire playlist table.
  - Artist folder-artwork enrichment checks `isFolderArtworkEnabled()` once per emission, and `prefetchArtistImages` deduplicates concurrent jobs and persists updates in a single `@Transaction`.

---

## 6. Verification & Profiling Checklist

- **Required local checks:**
  ```sh
  ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug
  ./gradlew :app:assembleRelease -Ppixelplayer.enableAbiSplits=false -Ppixelplayer.disableReleaseSigning=true
  ```
- **Compose Compiler Metrics:** Enable `-Ppixelplayer.enableComposeCompilerReports=true` when auditing skippability or parameter stability.
- **Baseline & Startup Profiles:** `baselineprofile/.../BaselineProfileGenerator.kt` exercises Startup, Library, Bookmarks, Search, Settings, Player Sheet (using `player_sheet_collapsed`/`player_sheet_expanded` resource IDs), Queue, and Lyrics. Regenerate profiles on a connected device via `./gradlew :baselineprofile:generateBaselineProfile`.
