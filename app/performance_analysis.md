# PixelPlayer Performance Architecture & Audit Notes

This document summarizes the performance architecture of PixelPlayer (unified FOSS edition, `com.pixel.player`, Room Schema v1, AGP `9.5.3`, Kotlin `2.5.0`, Compose BOM `2026.12.00`, Media3 `1.10.1`, NDK `27.2.12479018` ARM64 NEON DSP) across the full 12-wave optimization cycle and serves as a reference before modifying Compose rendering, animations, audio DSP, state collection, image pipelines, playback services, R8 rules, or Room schemas.

---

## 1. Compose Rendering, Graphics & Animation Guardrails

- **Compiler features active (`app-module.json`):** `StrongSkipping = true`, `IntrinsicRemember = true`, `OptimizeNonSkippingGroups = true`, `PausableComposition = true`. Verified Wave 12 release metrics: **3,461 skippable / 5,381 restartable composables**, **0 restartable non-skippable composables**, **6,014 / 6,023 memoized lambdas (99.85%)**, **913 effectively stable classes** (`82` explicitly marked `@Immutable`/`@Stable` + `compose_stability.conf`).
- **Zero-recomposition animation phase deferral (Draw / Layer phase):**
  - **Never** unwrap `animateFloatAsState` / `animateDpAsState` / `transition.animateFloat` / frame-driven `derivedStateOf` with `by` when the value is only consumed inside `Modifier.graphicsLayer { ... }`, lambda `Modifier.offset { IntOffset(...) }`, `Canvas`, or `drawWithContent { ... }`. Always hold the `State<T>` reference and read `.value` inside the graphics/layout/draw lambda.
  - Verified zero-recomposition `State<T>` deferral applied across:
    - `MainActivity` root cold-launch content fade (`contentAlphaState`, eliminating 36–72 root-tree recompositions during startup).
    - `UnifiedPlayerSheetV2` & `UnifiedPlayerSheetLayers`: `fullPlayerScaleState` and `fullPlayerOffsetState` read solely inside `graphicsLayer`/`offset` (stopping 60–120fps full-player recomposition on every queue sheet drag frame), and `visualCardShadowElevationState` read in draw-phase `graphicsLayer` (preventing `miniAppearProgress` from recomposing `UnifiedPlayerSheetV2`).
    - `PlayingEqIcon`: `activityState` read strictly inside `graphicsLayer` and `Canvas` (with early-exit when `<= 0f` and primitive `FloatArray` bar parameters).
    - `ExternalPlayerOverlay`: `currentPlaybackPosition` isolated into `ExternalPlayerProgressSection` so playback ticks never recompose the overlay card, artwork, or transport controls.
    - `LyricsSheet` & `LyricsWordHighlight`: `LyricLineRow` defers `scaleState`, `alphaState`, `blurRadiusState` to `graphicsLayer`, gates animations and `BlurEffectCache` behind `if (useAnimatedLyrics)`, skips `animateColorAsState` on word-synced lines with no plain/romanization/translation consumers, highlights words entirely in layer and draw blocks (a word reads the position only while it moves, and a new word recomposes nothing), caches `SyllableSpan` per `(layout, syllableStart, syllableEnd)` inside `TextLayoutHolder`, and reuses remembered sweep gradient color lists with inline edge math (zero per-frame `SyllableSpan`/`SweepEdge`/`List` allocations).
    - `FullPlayerContent` (`contentAlphaState`, `albumArtScaleState` across carousel/placeholder/seek-feedback overlay, and `DelayedContent` `contentBlendAlphaState` / `placeholderBlendAlphaState` with `derivedStateOf` visibility gating).
    - `RadioComponents` (`RadioLiveBadge` infinite `rememberInfiniteTransition` `pulseState`, eliminating an infinite 60–120fps recomposition loop during live radio playback).
    - `QueueBottomSheet` & `EmbeddedQueuePane` drag-reorder `scaleState`, and hoisted queue row padding (eliminating per-row `animateDpAsState` in `QueuePlaylistSongItem`).
    - Screen entrance transitions (`EqualizerScreen`, `AboutScreen`, `LicensesScreen`, `ExperimentalSettingsScreen`), `LibrarySortBottomSheet`, `LibraryActionRow`, `LyricsFloatingToolbar`, `CollectionPlaySplitButton`, `RecentlyPlayedRangeSelector`, `LibraryPlaylistsFabMenu`, `SetupScreen`, and removed dead constant `animateFloatAsState(1f)` in `SelectionHeader`.
  - Animated and scroll-driven offsets use lambda `Modifier.offset { IntOffset(...) }` (`AlbumDetailScreen`, `ArtistDetailScreen`, `EditTransitionScreen`, `LibraryScreen`).
  - `ExpressiveTopBarContent` defers subtitle/supporting-content alpha to `graphicsLayer` and skips `textMeasurer.measure(...)` when width compression is disabled.
  - `UnifiedPlayerOverlaysLayer` uses `Modifier.onSizeChanged` rather than `Modifier.onGloballyPositioned` on `QueueBottomSheet`, avoiding per-frame callbacks during sheet drag/animation.
- **Hot scrolling row, collage & shape caching:**
  - `EnhancedSongListItem` pre-allocates static corner shapes, removes redundant `.clip(surfaceShape)` on `Surface(shape = surfaceShape)`, fast-paths idle rows (`highlightProgress == 0f && selectionVisualProgress == 0f`) to skip 7 `lerpColor` calls and `HighlightMorphShape` allocation, caches `Size(px, px)`, and attaches `.graphicsLayer` only during selection mode (eliminating 10–15 idle RenderNodes per frame while scrolling).
  - `SegmentedItemShape`: caches all 16 corner-bitmask `RoundedCornerShape` combinations in `getSegmentedGridItemShape` (for `CardOuterCornerRadius` and `SongOuterCornerRadius`) and caches `startHalfShape()` / `endHalfShape()` singletons for standard segmented rows (zero per-item shape allocations across Albums/Artists/Playlists/Genres grids and Album list rows).
  - `RoundedStarShape`: precomputes and caches the unit star `android.graphics.Path` per `(sides, curve, iterations)` and applies rotation/scale/translation via `Matrix`, with static `Outline` caching by `Size.packedValue` — eliminating 360 `Pair<Float, Float>` / 720 boxed `Float` allocations and 1,080 trig calls per frame on the spinning Classic Collage star (~129,600 allocations/sec at 120fps).
  - `CollageShapes`, `CollageLayouts` & `CollageStage`: lazily builds per-ID masks, caches `fixedShape(id)`, writes `MorphMask.writePath` directly into `outPath.asAndroidPath()` using a reusable `android.graphics.Matrix`, and uses `rectsInto` + `DynamicCollageFrameCache` (`FloatArray`) with unrolled scalar 3-track math for `flux` and `seesaw` (**0 allocations per 60–120fps frame**).
  - `PlayerSheetDynamicShape` (`SheetInteractionState.kt`) caches its `Outline` for the shadow layer and the background. The card is clipped by two `PlayerCardClipShape`s with one radius each. Never clip a resizing surface to a round rect with different top and bottom radii: Skia has no analytic clip for it, so HWUI rasterises a mask of the whole surface on the CPU and uploads it on every frame.
  - `AlbumCarouselSelection` & `AutoSizingText`: removed nested `BoxWithConstraints` subcomposition in `AlbumCarouselSelection` (passing `carouselWidthOverride` from `FullPlayerContent`), moved `isFocusedItem` to `derivedStateOf`, and hoisted `AnnotatedString`/`Constraints` out of `AutoSizingText`'s binary search loop (retaining `BoxWithConstraints` incoming constraints so wrap-content modal sheet headers always measure accurately).
  - **Lossless variable font instancing & shared cache (`Type.kt`, `StatsScreen.kt`, `RecapComponents.kt`, `AudioBookmarksScreen.kt`):** Unused variable axes pinned via `fonttools.varLib.instancer` while preserving 100% of glyphs and all active axes (`gflex_variable.ttf`: `3.81 MB → 1.34 MB` [-64.9%]; `genre_variable.ttf`: `1.69 MB → 0.39 MB` [-76.8%]; `-3.86 MB` total), paired with a process-wide `ConcurrentHashMap` `FontFamily` cache.
  - `PlayPauseMorphButton` reuses a scratch `Matrix` and caches resting `pausedShape`/`playingShape` outlines by `Size.packedValue`; `NeuralMixDesign.MixPolygonShape` caches outlines by `Size.packedValue` with reusable `RectF`/`Matrix`.
  - `AlbumListItem`, `AlbumGridItemRedesigned`, and `ArtistListItem` attach `.seamlessSelectionScale` RenderNodes only while in selection mode, pre-allocate fallback shapes, and memoize variable display `TextStyle`.
  - `ShapeCache.RoundedPolygonShape` (`expressiveAvatar`, `expressiveClover`, `expressiveHero`) caches scaled `Outline.Generic` instances per `Size.packedValue` (4-entry LRU), avoiding per-row `Matrix` and `Path` allocations across Artists and Folders tabs.
  - `ExpressiveSongListItem` uses `ShapeCache.smooth12` directly on `SmartImage`; `DailyMixSection` memoizes header gradient `Brush` and pre-allocates `DailyMixStarShape` / `DailyMixDefaultThirdShape`.
- **Zero-allocation draw loops:** Canvas animations and custom shaders (`ShimmerBox`, `WaveformSeekbar` [primitive `FloatArray.sort()`], `BubblesLine`, `SineWaveLine`, `LyricsLoadingPlaceholder`, `MarqueeText`, `SettingHighlightModifier`, `ExpressiveScrollBar`, `MorphingPlayPauseIcon`, `NeuralMixDesign`, `MiniPlayerContentInternal` [cached ring `Stroke` + memoized `TextStyle`], `BandPlot` [equalizer curve: cached `Path`/`Stroke`/`PathEffect` + primitive `FloatArray` levels; a drag redraws without recomposing the screen]) pre-allocate `Path` objects with `rewind()`, cache `Brush`/`Stroke`/`Outline` in `drawWithCache`, and defer animated values to draw phase. `MarqueeText` uses a cached `BlendMode.DstOut` horizontal gradient brush with animated `Float` alpha for zero per-frame allocations.
- **Offscreen compositing (`ScreenWrapper.kt`):** `CompositingStrategy.Offscreen` stays on for as long as a non-root screen is open, on that screen and on the main tab behind it. Main tabs alone use `Auto`. The cost of the permanent layer has not been measured.
- **Blurred cover background (`PlayerCoverBackdrop.kt`):** The cover is decoded at 96 px, blurred and toned once on `Dispatchers.Default`, and then only stretched behind the player. No `RenderEffect` runs per frame. Keep it that way.
- **Half-resolution expansion blur (`HalfResolutionBlur.kt`):** The app behind the expanding player is blurred in a layer of half its width and height with half the radius. A new radius only swaps the effect and does not record the content again. Full-screen blur buffers took 7.5–9.5 ms each to allocate.
- **Decorative motion runs at 60 fps (`DecorativeFrames.kt`):** The collage, the wavy seek bar, the equaliser bars and the word highlight in synced lyrics move through `runOnDecorativeFrames`, `advanceOnDecorativeFrames` or `rememberLoopingPhase`, which share one pacer so that all of them update on the same vsyncs. New endless animations should use them too; a plain `withFrameNanos` or `rememberInfiniteTransition` loop keeps the whole screen drawing at 120 fps. `WavyProgressTrack` draws Material's determinate wave itself because Material's phase cannot be paced. `Modifier.preferredFrameRate` is not used: its vote applies to the window and could slow other animations.
- **Lazy layout slot reuse & scroll isolation:**
  - All scrolling `LazyColumn` / `LazyRow` / `LazyVerticalGrid` `items(...)` and `itemsIndexed(...)` blocks provide stable `key`s and explicit `contentType`s across Library, Home, Search, Queue, Lyrics, Song Picker, File Explorer, Radio, Navidrome/Jellyfin dashboards, Cloud Downloads, Settings, Backup/Setup, Stats, Licenses, and About screens.
  - `LibrarySongsTab`, `LibrarySongsAndFavoritesTabs`, and `LibraryMediaTabs` wrap `canScrollForward || canScrollBackward` inside `derivedStateOf` so scrollbar visibility checks do not recompose the parent list container on every scroll frame.
- **Cached date & regex formatters:** Hot screens and repositories (`StatsScreen`, `RecentlyPlayedScreen`, `RecapPeriodText`, `SettingsCategoryScreen`, `DeviceCapabilitiesScreen`, `BackupModuleSelectionDialog`, `SetupScreen`, `PlaybackStatsRepository`) use cached thread-safe `DateTimeFormatter` instances and pre-compiled `Regex` constants rather than per-call `SimpleDateFormat` / `DateTimeFormatter.ofPattern` / `Regex(...)` allocations.

---

## 2. State Management & Recomposition Isolation

- **Zero unnecessary ViewModels on cold start & player/queue open:**
  - `HomeScreen` no longer instantiates `SettingsViewModel` (eliminating `FileExplorerStateHolder`, `BackupManager`, `HiFiCapabilityChecker`, and 12+ `combine` coroutines across 85+ settings from app launch); it reads a dedicated 4-field `@Immutable HomeCollageSettings` slice and `refreshLibrary()` directly on `PlayerViewModel`.
  - `QueueBottomSheet` and `EmbeddedQueuePane` no longer instantiate `SettingsViewModel`; they read `showQueueHistory` and `defaultPlaybackSpeed` directly from `PlayerViewModel`, keeping the entire `SettingsViewModel` graph off Full Player and Queue expansion.
  - `FullPlayerContent` instantiates `AudioBookmarksViewModel` lazily inside `if (showSaveBookmarkDialog)`, keeping bookmarks DB observation off Full Player prewarm and playback.
  - `HomeScreen` instantiates `StreamingProviderLoginViewModel` lazily inside `if (showStreamingProviderSheet)`. `NavidromeAccounts` opens its `EncryptedSharedPreferences` through the Keystore, so anything created with `MusicService` or the first frame takes `NavidromeAccountsLoader`, which opens it on IO. `NavidromeAccountPresence` tells whether an account may exist without opening the store.
  - `StatsViewModel.init` computes the initial `WEEK` summary once (`loadInitialWeekAndHomeOverview`) and shares it across `uiState`, `weeklyOverview`, and `homeOverviewState`, halving cold-start history crunching.
  - `LibraryScreen` instantiates `SongInfoBottomSheetViewModel` lazily only when `SongInfoBottomSheet` opens; `SettingsCategoryScreen` defers `M3uSyncViewModel`/`SmartMixViewModel` to `SettingsCategory.LIBRARY` and `StatsViewModel` to the regenerate-stats dialog.
- **Lazy `LibraryStateHolder` & Split DataStore (`EqualizerDataStore`, `UserPreferencesRepository`):**
  - `LibraryStateHolder` no longer materializes eager full-library `allSongs`/`allSongsById`/`albums`/`artists`/`musicFolders` snapshots on cold start (Songs/Albums/Artists/Liked are backed directly by Room Paging 3, Folders observe lazily on first tab open), using a bounded 512-entry LRU cache (`recentSongsCache`) + chunked DB fallback for playback queue/media-item resolution (saving **25–45 MB** persistent RAM on large libraries).
  - Equalizer preferences (23 keys including large JSON blobs) live in a dedicated `equalizer_settings` DataStore (`@EqualizerDataStore`) migrated atomically via `EqualizerPreferencesMigration`, isolating EQ slider writes from ~130 UI preference collectors.
  - All 100+ DataStore preference flows in `UserPreferencesRepository`, `EqualizerPreferencesRepository`, and `BackupHistoryRepository` use `.distinctUntilChanged()` with raw-string pre-deduplication before JSON deserialization; startup default migrations (`ensureLibrarySortDefaults`, `migrateTabOrder`, `migrateGenresTab`) guard against redundant cold-start DataStore write-locks/`fsync`s; `readUseFolderAlbumArtBlocking` reads a mirrored `SharedPreferences` fast flag instead of blocking on DataStore's protobuf mutex.
- **Narrow state slices:**
  - `DailyMixSection` isolates `PlaylistViewModel`, `playlistUiState`, `favoriteSongIds`, and `selectedSongForInfo` inside `DailyMixSongInfoOverlay`.
  - `LibraryMediaTabs` reuses `playerViewModel.hasCurrentSongState` instead of constructing 3 duplicate `.map { ... }.distinctUntilChanged()` flows.
  - Shared `PlaybackHighlightState` (`currentSongId`, `isPlaying`) hoisted to list level in `LibrarySongsTab`, `LibrarySongsAndFavoritesTabs`, `AlbumDetailScreen`, `PlaylistDetailScreen`, and `LibraryScreen` folders, read per row through `derivedStateOf` (zero per-row Flow collectors).
  - `UnifiedPlayerSheetV2` isolates `navController.currentBackStackEntryAsState()` inside `PlayerSheetPredictiveBackNavHost` and defers `miniAppearProgress` / predictive-back collapse reads to layout/draw phases.
  - `LyricsSheet` / `EmbeddedLyricsPane` combine 11 preference flows into one deduped `LyricsDisplayPrefs` flow and pass `currentPositionProvider: () -> Long` to `PlayerSeekBar`.
  - `QueueBottomSheet` / `EmbeddedQueuePane` avoid composition-phase side effects and backwards writes (`QueueKeySyncHolder` + `LaunchedEffect(isReordering)`).
  - `MainActivity` isolates theme preferences and navigation-bar chrome state from root recomposition; `LocalMaterialTheme` uses `compositionLocalOf`.
  - `AlbumDetailViewModel`, `MainViewModel.isLibraryEmpty`, `LibraryScreen.isLibraryContentEmpty`, and `RecapViewModel` query narrow IDs/counts instead of materializing full library tables.

---

## 3. Cold Startup, Main-Thread Hygiene & Background Services

- **Idle-deferred startup & lazy cold DI (`PixelPlayerApplication`, `MainActivity`, `AppModule`, `DualPlayerEngine`, `MusicService`, `ConnectivityStateHolder`):**
  - `HiltWorkerFactory` is injected via `dagger.Lazy<HiltWorkerFactory>`.
  - Non-critical background coordinators (`SyncManager`, `M3uSyncCoordinator`, `UpdateCheckScheduler`, `LoudnessScanScheduler`, `AdvancedPerformanceDiagnosticsController`) start via `Looper.myQueue().addIdleHandler` (with a 1.5s fallback) after first-frame draw, and cold-start `ProcessLifecycleOwner` callbacks wait for `deferredCoordinatorsStarted`.
  - `MainActivity` injects `SyncManager`, `AutoMediaBrowseTree`, and `AppIconSwitcher` lazily via `dagger.Lazy<...>`.
  - **No `Retrofit` / `CloudStreamProxy` / duplicate `Gson` on local cold start** (`JellyfinApiService`, injected by `CloudSongLyricsSource`, still builds an `OkHttpClient`)**:** `AppModule.provideImageLoader` passes `.okHttpClient { okHttpClient.get() }`; `NavidromeCoilFetcher.Factory`, `JellyfinCoilFetcher.Factory`, `LyricsRepositoryImpl`, `ArtistImageRepository`, `DailyMixManager`, `PlaybackStatsRepository`, and `DualPlayerEngine` all defer `OkHttpClient`, Retrofit APIs, shared `Gson`, `NavidromeStreamProxy`, `JellyfinStreamProxy`, and `CloudOfflineRepository` via `dagger.Lazy<...>`; `SafeHttpDataSource.Factory` builds its `publicClient` and `loopbackClient` lazily on first HTTP open; all 3 Retrofit builders (`LRCLIB`, `Deezer`, `ListenBrainz`) share the singleton `Gson` instance instead of allocating separate `Gson()` registries.
  - `MusicService` injects `AutoMediaBrowseTree`, `AutomationCommandRunner`, and `RadioLibraryStore` via `dagger.Lazy<...>`; `DualPlayerEngine` resolves `AudioManager` lazily; `ConnectivityStateHolder` resolves `ConnectivityManager`, `WifiManager`, `BluetoothManager`, `BluetoothAdapter` (Binder IPC), and `AudioManager` lazily on `connectivityIoScope` instead of blocking the Main thread during DI construction.
- **Single-pass data builders, fast Room mapping & zero-allocation sorting:**
  - `Extensions.normalizeMetadataText()` fast-paths clean non-NUL ASCII strings in a single char scan, skipping mojibake scanning, NUL replacement, and ICU JNI `Normalizer.normalize()` calls across tens of thousands of Room rows during library loads.
  - `SongEntity.parseArtistsJson()` fast-paths blank/`"[]"` payloads and uses indexed `ArrayList(len)` instead of `IntRange.map`.
  - `LibraryStateHolder` coalesces `songsJob`'s `toImmutableList()` and `HashMap` build into a single `Dispatchers.Default` hop, eliminates redundant `sortSongs()` launches on every emission, and uses zero-allocation `String.CASE_INSENSITIVE_ORDER` comparators across `sortAlbumsList`, `sortArtistsList`, `sortFoldersList`, and `sortGenresList`.
  - `FolderTreeBuilder` precomputes root prefix strings once, normalizes paths in a single pass, and sorts with `String.CASE_INSENSITIVE_ORDER` (eliminating `O(songs * depth)` temporary string allocations and per-comparison `.lowercase()` allocations).
  - `ArtistImageRepository.prefetchArtistImages()` avoids re-reading `externalArtistImagesEnabledFlow.first()` for every artist inside the batch.
- **Off-Main I/O & BroadcastReceiver hygiene:** Lyrics imports, storage/permission checks, M3U I/O, shortcuts, crash log reads, widget broadcasts (`WidgetUpdateReceiver`), Bluetooth auto-play (`BluetoothAutoPlayReceiver`), and automation intents (`AutomationReceiver`) run off the Main thread with `goAsync()` + `Dispatchers.IO`. Kuromoji tokenizer uses a `SoftReference` so it can be reclaimed under memory pressure.
- **Playback engine & widgets:**
  - `TransitionController` cancels on pause, verifies track identity across delays, clears `pauseAtEndOfMediaItems` in a `finally` guard on cancellation (preventing auto-advance stalls), sleeps with a single speed-scaled wall-clock delay, and defers `engine.prepareNext` until 12s before transition.
  - `MusicService` handles cold-start Glance widget playback actions under temporary foreground protection, awaits snapshot restoration before dispatching, verifies `playerIndex` in O(1) before linear fallback, builds `PlaybackQueueItemSnapshot` lists off Main on `Dispatchers.Default`, and checks installed Glance widget IDs on `Dispatchers.IO`; `LyricsWidgetUpdater` skips all IPCs when no Lyrics widget is placed.
  - `MediaStoreObserver` and `SyncManager` guard `ProcessLifecycleOwner.get().lifecycle.addObserver(...)` with a Main-Looper check (`Handler(Looper.getMainLooper()).post`) so off-Main lazy DI construction never throws `IllegalStateException`.
  - **Real-time Audio DSP (`EqualizerDsp`, `EqualizerAudioSink`, `EqualizerNativeDsp`, `app/src/main/cpp/equalizer_neon.cpp`):**
    - Zero audio-thread allocations (`ByteBuffer.duplicate()` eliminated), bit-exact reciprocal shifts, O(1) `isBypassed`, compact `activeSlots` + steady-state single-block processing.
    - Native C++ / **ARM64 NEON `float64x2_t` FMA** backend (`libpixelplayer_dsp.so`, `6.2 KB`, 16 KB page-aligned) processing stereo Left/Right channels in parallel plus an L1-cache-tiled (64-frame) zero-copy `GetDirectBufferAddress` PCM16 LE fast path (**12.44× faster** than Wave 9 Kotlin on Galaxy S24 Ultra: `40.05 ms` vs `498.28 ms` for 400×2048 stereo 48 kHz frames across 13-band EQ + Bass Boost + PEQ + Virtualizer + Limiter, `maxDoubleDiff = 5.284e-13`, **`maxPcmDiff = 0` bit-exact**; automatic pure-Kotlin fallback on JVM tests).
  - **Zero-regex Lyrics Romanization & On-Demand Kuromoji (`LyricsUtils`, `OnDemandIpadicTokenizer`, `LyricsfileParser`):**
    - Replaced all 17 per-character/in-loop `Regex` compilations with `HashSet<Char>` / cached `Regex` constants and cached `HanyuPinyinOutputFormat` & ICU `Transliterator`.
    - Replaced bundled 31.88 MB `kuromoji-ipadic` with 97 KB `kuromoji-core` + SHA-256-verified on-demand `.bin` dictionary download into `filesDir` and instant Android API 30+ ICU Kana fallback.
    - Replaced `snakeyaml` with a self-contained fuzz-hardened YAML subset parser in `LyricsfileParser`.
  - `SyncWorker` uses `INCREMENTAL` periodic maintenance, chunks LRC lookups by 900, and gates `MediaExtractor` with `finally { release() }`. `isSongUnchanged` compares only path, duration and MediaStore dates, which are stored as MediaStore reports them. Artist and album ids are the app's own and tags come from the files, so comparing those makes one added song rescan the whole library.

---

## 4. Images, Low-RAM Adaptation & Caching

- **Adaptive Coil pipeline (`AppModule.provideImageLoader`):**
  - Single `ImageLoader` with dedicated `Dispatchers.IO` fetcher and `Dispatchers.Default` decoder dispatchers, hardware bitmaps enabled, and lazy cloud fetchers that never block decoder threads on slow remote servers.
  - Adapts cache budgets to `ActivityManager.isLowRamDevice` and `memoryClass` with `.allowRgb565(true)` enabled globally (Coil applies RGB_565 only to opaque non-alpha images, halving album-art bitmap RAM and GPU texture upload bandwidth):
    - **Low-RAM devices:** `16 MB` memory cache, `50 MB` disk cache.
    - **Mid-RAM devices (`memoryClass <= 256 MB`):** `28 MB` memory cache, `80 MB` disk cache.
    - **High-RAM devices (`memoryClass > 256 MB`):** `40 MB` memory cache, `100 MB` disk cache.
- **Zero `SubcomposeAsyncImage` (`11 → 0`), memoized `ImageRequest`s & right-sized decodes:**
  - Eliminated all 11 `SubcomposeAsyncImage` call sites (including nested double-`SubcomposeAsyncImage` in `OptimizedAlbumArt`) across `OptimizedAlbumArt` and `SmartImage`, replacing them with standard `AsyncImage` / `rememberAsyncImagePainter` layered in `Box` (zero `BoxWithConstraints` subcomposition).
  - Deduplicates `painterResource(placeholderResId)` when `errorResId == placeholderResId`, preserves explicit `ImageRequest.defined.sizeResolver` sizes (`AlbumArtCollage`), memoizes `ImageRequest`s in `ArtistDetailScreen` (with `graphicsLayer` parallax fade) and `AboutScreen`, and right-sizes thumbnails (`AlbumListItem` `512x512 -> 256x256` [4× less RAM/decode], `AlbumGridItemRedesigned` `512x512 -> 384x384` [44% less RAM/decode], plus explicit `targetSize` across `DailyMixScreen`, `QuickFillScreen`, `GenreCategoriesGrid`).
- **Throttled artwork cache mtime & adaptive MediaSession bitmaps:**
  - `AlbumArtUtils.touchCachedFileIfStale()` throttles `File.setLastModified()` LRU touches to once every 6 hours, eliminating ~99.9% of synchronous `utimensat` filesystem metadata writes during scrolling and library scans.
  - `CoilBitmapLoader` caps MediaSession/notification/AVRCP artwork at `384x384` on low-RAM devices (`512x512` otherwise) and reuses non-recycled `BitmapDrawable.bitmap` directly without an extra dispatcher hop or copy.
- **~250× faster dynamic palette extraction (`ColorRoles.kt`):**
  - `selectSeedColorArgbFromPixels` builds a single `QuantizedColorEntry` list (`<= 128` `Hct.fromInt` calls from `QuantizerCelebi.quantize`) and shares it across `isMostlyNeutralArtwork`, `calculateRepresentativeArtworkColor`, `scoreQuantizedColors`, and `refineSeedColorArgb` — cutting per-cover CAM16/HCT conversions from ~33,024 down to <=128 (~258× fewer CPU math operations and ~65,000 fewer object allocations per album art theme extraction).
- **Lazy-safe memory trimming (`PixelPlayerApplication.onTrimMemory`):** Guards trimming behind `imageLoaderCreated` and `deferredCoordinatorsStarted` so background low-memory trims never instantiate cold Hilt singletons just to clear empty caches.
- **Safe palette extraction (`ColorSchemeProcessor`) & bounded remote cache (`RemoteArtworkCache`):** `CachePolicy.READ_ONLY` without redundant bitmap copies; 20 MB per-file cap and 100 MB LRU eviction.

---

## 5. Room Database & Queries (Schema v1)

- **WAL, memory-mapped I/O & connection tuning (`PixelPlayerDatabase.onOpen`):** Configures `synchronous = NORMAL`, `temp_store = MEMORY`, `cache_size = -8000`, `mmap_size = 33554432` (32 MB memory-mapped reads), and `busy_timeout = 5000` via `db.query(...).use { it.moveToFirst() }`; `SyncWorker` runs `PRAGMA optimize` after library scans.
- **Schema v1 baseline (`LibraryQueryPlanTest`, `PlaylistSchemaTest`, `NavidromeAccountsSchemaTest`):** `com.pixel.player` starts from one consolidated schema without migrations; data from PixelPlayerOSS arrives through backup restore.
  - Navidrome/Subsonic tables are partitioned by account with composite primary keys `(account_id, id)`.
  - Album, artist, album-artist, genre, folder, and source/URI lookups use composite covering indexes, e.g. `songs(album_id, source_type, parent_directory_path)`, plus `offline_tracks(state, created_at)`.
  - Sorting and listening history:
    - `SyncWorker` stores `songs.date_added` in epoch ms, so `ORDER BY date_added` uses an index directly instead of runtime `CASE` division.
    - Text columns are `COLLATE NOCASE`, with composite sort indexes (`index_songs_title_id`, `index_songs_artist_name_title_id`, `index_songs_album_name_disc_number_track_number_id`, `index_songs_date_added_id`, `index_songs_duration_id`, `index_albums_title_id`, `index_albums_artist_name_id`, `index_albums_album_artist_id`, `index_artists_name_id`, `index_favorites_isFavorite_timestamp_songId`).
    - Listening history lives in the indexed SQLite WAL table `playback_events` (`PlaybackEventEntity` / `PlaybackEventDao`) with one-time lazy `playback_history.json` migration, replacing full-file Gson rewrites on every track completion with single-row WAL inserts.
- **Static `@RawQuery` SQL & O(log N) Keyset Pagination (`LibraryQueryBuilder`, `SongKeysetPagingSource`):**
  - `LibraryQueryBuilder` emits exact whitelisted SQL per active sort/filter (eliminating `ORDER BY CASE WHEN` and unused `(:applyDirectoryFilter = 0 OR ...)` predicates); real Android SQLite `EXPLAIN QUERY PLAN` verifies **0 `TEMP B-TREE FOR ORDER BY`** across title, artist, date added, duration, and favorites sorts.
  - `SongKeysetPagingSource` uses SQLite row-value B-tree seeks `(col, id) > (?, ?)` / `< (?, ?)` for sequential forward/backward scrolling with exact placeholder counts (`itemsBefore`/`itemsAfter`) and Room `InvalidationTracker` invalidation.
- **Targeted sync counts, scoped triggers & lean projections:** `incrementalSyncMusicData` updates only affected album/artist counts (`refreshAlbumSongCountsByIds`/`refreshArtistTrackCountsByIds`) when no songs were deleted; `SyncWorker` carries `parentDir` directly on `RawSongData` (no `File().parent` per song); `trg_songs_fts_update` fires only when `title` or `artist_name` changes; list/paging/search queries project `NULL AS lyrics`; bulk lookups/inserts chunk by `900`.

---

## 6. R8 Keep-Rule Hygiene & Release Shrinking

Release builds enable full R8 shrinking, optimization, obfuscation (`isMinifyEnabled = true`), resource shrinking (`isShrinkResources = true`), locale filtering (`localeFilters`), and Baseline Profile DEX layout optimization (`dexLayoutOptimization = true`).

Audited via bytecode reflection inspection (`javap`) and AGP 9.3.1 `:app:analyzeReleaseR8Config`:

| Metric | Baseline | Wave 1 | Wave 7 | Final (Wave 12) | Total Delta |
| --- | --- | --- | --- | --- | --- |
| **R8 Optimization Score** | 94.79% | 96.19% | 98.83% | **98.83%** | **+4.04 pp** |
| **R8 Obfuscation Score** | 94.95% | 96.36% | 99.00% | **99.00%** | **+4.05 pp** |
| **R8 Shrinking Score** | 94.91% | 96.31% | 98.95% | **98.96%** | **+4.05 pp** |
| **App-Subsumed Rules** | 5 | 0 | 0 | **0** | **-5** |
| **Universal Release APK (disk)** | 47 MB | 47 MB | 46 MB | **30.97 MB** | **-16.0 MB (-34.1%)** |
| **Universal Release APK (uncomp)** | — | — | 73.35 MB | **34.31 MB** | **-39.04 MB (-53.2%)** |
| **Split `arm64-v8a` Release APK** | — | — | — | **23.86 MB** | `25,020,867` bytes |
| **Split `armeabi-v7a` Release APK** | — | — | — | **23.34 MB** | `24,475,363` bytes |

Key bytecode-verified rule & dependency cleanups (`app/proguard-rules.pro`, `app/build.gradle.kts`):
- Removed `capturable` (replaced by Compose `rememberGraphicsLayer().toImageBitmap()`), `coreLibraryDesugaring` (`minSdk = 30` provides native Java 8 APIs), `snakeyaml`, `accompanist-permissions`, `accompanist-drawablepainter`, dead `assets/vm_new.js`, and bundled 31.88 MB `kuromoji-ipadic` (replaced with 97 KB `kuromoji-core` on-demand loader); stored `assets/nlp/artist-genres.txt.gzip` gzipped (about 10 KB smaller than the APK's own compression). The extension must not be `.gz`: the Android build unpacks such assets and drops the extension.
- Fonts are stored uncompressed (`noCompress += "ttf"`) so that Android maps them from the APK instead of inflating them before the first frame.
- `EmbedArtProfileTask` packages the baseline profile as `assets/art-profile/baseline.prof`. ART on Android 15 and later compiles the app with it during installation, also outside app stores; `assets/dexopt/` still serves older versions through ProfileInstaller.
- Added narrow JNI keep rule for `EqualizerNativeDsp { native <methods>; }` and removed redundant rules subsumed by bundled library consumer rules (`media3-*`, `glance-appwidget`, `gson` 2.14.0, `jsyn`, `jaudiotagger`, `ktor`, `pinyin4j`, `data.model.**`).

---

## 7. Live Physical Device Benchmarks (Samsung Galaxy S24 Ultra `SM-S928B`, Android 17 / SDK 37)

Verified after regenerating fresh Wave 1–12 Baseline & Startup Profiles (`startup-prof.txt`: `39,152` rules [`+4,000` added / `-3,828` stale removed]; `baseline-prof.txt`: `60,170` rules):

| Benchmark / Hardware Test | Baseline / Reference | Optimized (Waves 8–12) | Delta |
| --- | --- | --- | --- |
| **Cold Startup TTID** (`StartupBenchmarks`, 7 iters, median) | 345.53 ms (same build, no profile) | **279.01 ms** (min `264.68 ms`) | **-66.52 ms (-19.3%)** |
| **Cold Startup TTFD** (`StartupBenchmarks`, 7 iters, median) | 429.71 ms (same build, no profile) | **311.58 ms** (min `290.05 ms`) | **-118.13 ms (-27.5%)** |
| **Player Sheet Open/Close CPU** (`PlayerSheetAnimationBenchmarks`, 6×2,815 frames @ 120 Hz) | — | **P50 `9.94 ms` · P90 `15.27 ms` · P95 `19.04 ms` · P99 `28.88 ms`** | 336 of 17,035 frames (2.0%) missed the app deadline |
| **ARM64 NEON C++ DSP** (`EqualizerNativeDspTest`, 400×2048 stereo 48 kHz frames, 13-band + PEQ + Virtualizer + Limiter) | 498.28 ms (Wave 9 Kotlin) | **40.05 ms** (`0.23%` 1-core CPU) | **12.44× faster · 0 LSB diff** |
| **Room v1 & Keyset `EXPLAIN QUERY PLAN`** (`LibraryQueryPlanTest`) | Temp B-tree sorts | `COLLATE NOCASE` + Keyset B-tree seeks | **0 `TEMP B-TREE FOR ORDER BY`** |

- The cold start rows compare one build with and without its Baseline Profile (`CompilationMode.None`). They show what the profile gains, not what these changes gain over `master`.
- About 68% of the player sheet frames come from static screens between gestures, so the percentiles do not describe the gestures alone.

### Against `master`, same phone and benchmark APK

Medians, with the range in brackets. "PR 3056" is `24eef1fc3`; the last column adds the single-radius card clip, the half-resolution blur, 60 fps decorative motion, the background Navidrome store, stored fonts and the embedded profile.

| Metric | `master` (`5f40c17b3`) | PR 3056 | With the changes above |
| --- | --- | --- | --- |
| Sheet gestures: frames past the app deadline (`PlayerSheetGestureBenchmarks`) | 4.9% (4.4–6.7) | 6.2% (5.2–7.8) | **1.8%** (1.6–3.3) |
| Sheet gestures: frame CPU time P50 / P90 | 11.9 / 19.6 ms | 12.6 / 21.4 ms | **9.1 / 12.5 ms** |
| Sheet gestures: card-sized texture uploads | 457 | 443 | **0** |
| Sheet gestures: GPU memory allocation | 832 ms | 817 ms | **47 ms** |
| Untouched Home, music playing (`IdleScreenBenchmarks`) | 120 fps, 1,072 ms app CPU/s | not measured | **62 fps, 862 ms/s** |
| Untouched full player, music playing | 120 fps, 945 ms app CPU/s | not measured | **62 fps, 632 ms/s** |
| Cold start TTID / TTFD, baseline profile | 291 / 359 ms | 286 / 319 ms | **238 / 276 ms** |
| Library flings: frames past the app deadline (`LibraryScrollBenchmarks`) | 0.2% (0–0.7) | not measured | not measured |

- First launch after a clean sideload, 10 installs each, embedded profile and stored fonts against the same dex without them: median 284 → 241 ms (227–324 against 186–274).
- CPU figures include tracing overhead, and the CPU clocks were not fixed.
- The baseline profiles were not regenerated for these changes.

---

## 8. Verification & Profiling Checklist

- **Required local checks:**
  ```sh
  ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:lintDebug
  ./gradlew :app:assembleRelease -Ppixelplayer.enableAbiSplits=true -Ppixelplayer.disableReleaseSigning=true
  ```
- **Compose Compiler Metrics:** Enable `-Ppixelplayer.enableComposeCompilerReports=true` when auditing skippability or parameter stability (`app/build/compose_compiler_metrics/` and `app/build/compose_compiler_reports/`).
- **R8 Config Analysis:** Run `:app:analyzeReleaseR8Config -Ppixelplayer.enableAbiSplits=false -Ppixelplayer.disableReleaseSigning=true` to inspect keep-rule blast radius in `app/build/reports/r8/`.
- **Baseline & Startup Profiles:** Regenerate profiles on a connected Android 13+ device via `./gradlew :app:generateReleaseBaselineProfile -Ppixelplayer.enableAbiSplits=false -Ppixelplayer.disableReleaseSigning=true`.
- **Macrobenchmarks:** Run `./gradlew :baselineprofile:connectedBenchmarkAndroidTest -Ppixelplayer.enableAbiSplits=false -Ppixelplayer.disableReleaseSigning=true`.
