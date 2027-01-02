package com.pixel.player.data.worker

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.provider.MediaStore
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pixel.player.data.backup.restore.TransferredLibrary
import com.pixel.player.data.cue.CueLibraryScanner
import com.pixel.player.data.cue.CueScanResult
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.diagnostics.AdvancedPerformanceDiagnostics
import com.pixel.player.data.diagnostics.PerformanceMetrics
import com.pixel.player.data.media.AudioMetadataReader
import com.pixel.player.data.media.normalizeArtistMetadataValues
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.ArtistSettings
import com.pixel.player.data.preferences.CueFoldersPreferences
import com.pixel.player.data.preferences.LocalAlbumGroupingSettings
import com.pixel.player.data.preferences.MixPreferences
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.media.ExplicitTag
import com.pixel.player.data.repository.LyricsRepository
import com.pixel.player.data.repository.ArtistImageRepository
import com.pixel.player.data.service.PlaybackActivityTracker
import com.pixel.player.presentation.viewmodel.ColorSchemeProcessor
import com.pixel.player.utils.AlbumArtCacheManager
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.AudioMeta
import com.pixel.player.utils.AudioMetaUtils.getAudioMetadata
import com.pixel.player.utils.AudioMetaUtils.readTagLibAudioMeta
import com.pixel.player.utils.DirectoryRuleResolver
import com.pixel.player.utils.buildLocalAudioSelection
import com.pixel.player.utils.isOnMountedVolume
import com.pixel.player.utils.normalizeMetadataTextOrEmpty
import com.pixel.player.utils.traceAsyncSection
import dagger.Lazy
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import timber.log.Timber

enum class SyncMode {
    INCREMENTAL,
    FULL,
    REBUILD
}

private val EMBEDDED_METADATA_FIRST_EXTENSIONS = setOf(
    "mp3",
    "flac",
    "wav",
    "opus",
    "ogg",
    "oga",
    "aiff",
)

/** File formats whose tag models commonly retain metadata that MediaStore flattens or drops. */
internal fun shouldReadEmbeddedMetadata(
    filePath: String,
    deepScan: Boolean,
    rawArtist: String,
    rawAlbum: String
): Boolean {
    val extension = File(filePath).extension.lowercase(Locale.ROOT)
    return deepScan ||
        extension in EMBEDDED_METADATA_FIRST_EXTENSIONS ||
        isDefaultMetadata(rawArtist) ||
        isDefaultMetadata(rawAlbum)
}

/**
 * Maps [items] concurrently (at most [concurrencyLimit] at a time), preserving input order,
 * but isolates failures per item: an item whose [transform] throws is reported to [onFailure]
 * and skipped instead of cancelling the whole batch. One unreadable or corrupt file must not
 * fail the entire library sync and leave every other song unindexed. Cancellation of the
 * calling scope still propagates, so a replaced/stopped sync is not mistaken for a failure.
 */
internal suspend fun <T, R> mapConcurrentlySkippingFailures(
    items: List<T>,
    concurrencyLimit: Int,
    onFailure: suspend (item: T, error: Exception) -> Unit,
    transform: suspend (T) -> R
): List<R> = coroutineScope {
    val semaphore = Semaphore(concurrencyLimit)
    items.map { item ->
        async {
            semaphore.withPermit {
                try {
                    transform(item)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onFailure(item, e)
                    null
                }
            }
        }
    }.awaitAll().filterNotNull()
}

/**
 * A scan that skipped songs may still upsert what it read, but it must never drive a
 * destructive step: a REBUILD replaces the whole local library with the scan result, so a
 * partial scan would delete every skipped song (favorites and lyrics included).
 */
internal fun canCommitLocalScan(rebuild: Boolean, skippedCount: Int): Boolean =
    !rebuild || skippedCount == 0

/**
 * A REBUILD that [canCommitLocalScan] refused is retried a few times in case the unreadable
 * rows were transient. A row that stays unreadable would otherwise retry forever and hold the
 * unique sync work (blocking KEEP-enqueued syncs), so the run then fails with the stored
 * library untouched.
 */
internal fun shouldRetryPartialRebuild(
    runAttemptCount: Int,
    maxRetries: Int = SyncWorker.MAX_PARTIAL_REBUILD_RETRIES
): Boolean = runAttemptCount < maxRetries

/**
 * The sync watermark and the one-shot rescan flags only advance after a complete scan, up to
 * [maxPartialDeferrals] consecutive partial scans. Advancing them past a transiently skipped song
 * would exclude it from later incremental scans; bounding deferrals stops a permanently corrupt
 * MediaStore row from looping full/deep rescans forever.
 */
internal fun shouldAdvanceSyncWatermark(
    skippedCount: Int,
    consecutivePartialScans: Int = 0,
    maxPartialDeferrals: Int = SyncWorker.MAX_PARTIAL_SCAN_DEFERRALS
): Boolean = skippedCount == 0 || consecutivePartialScans >= maxPartialDeferrals

/**
 * Clears the artist-rescan flag and stamps the current artist parser version whenever a sync
 * already processed the full library (including a fresh install), so a brand-new install does
 * not immediately trip the parser-upgrade flag right after recording `LAST_SYNC_TIMESTAMP`.
 */
internal fun shouldClearArtistSettingsRescan(
    rescanRequired: Boolean,
    forceProcessAll: Boolean,
    isFreshInstall: Boolean
): Boolean = rescanRequired || forceProcessAll || isFreshInstall

internal fun isDefaultMetadata(value: String): Boolean {
    val lower = value.trim().lowercase(Locale.ROOT)
    return lower.isEmpty() ||
        lower == "<unknown>" ||
        lower == "unknown" ||
        lower == "unknown artist" ||
        lower == "unknown album"
}

@HiltWorker
class SyncWorker
@AssistedInject
constructor(
        @Assisted appContext: Context,
        @Assisted workerParams: WorkerParameters,
        private val musicDao: MusicDao,
        private val userPreferencesRepository: UserPreferencesRepository,
        private val lyricsRepository: LyricsRepository,
        private val cloudSyncCoordinator: CloudSyncCoordinator,
        private val artistImageRepository: ArtistImageRepository,
        private val localLibraryChangeTracker: LocalLibraryChangeTracker,
        private val localSongStore: LocalSongStore,
        private val songIdMoves: SongIdMoves,
        private val mixPreferences: Lazy<MixPreferences>,
        private val colorSchemeProcessor: Lazy<ColorSchemeProcessor>,
        private val transferredLibrary: Lazy<TransferredLibrary>,
        private val cueFoldersPreferences: CueFoldersPreferences,
        private val cueLibraryScanner: CueLibraryScanner
) : CoroutineWorker(appContext, workerParams) {

    private val contentResolver: ContentResolver = appContext.contentResolver
    private val scanState by lazy {
        applicationContext.getSharedPreferences(SYNC_WORKER_STATE_PREFS, Context.MODE_PRIVATE)
    }
    private var minSongDurationMs: Int = 10000
    @Volatile private var notificationRefused = false
    @Volatile private var lastNotificationMs = 0L

    private fun hasMediaReadPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            android.Manifest.permission.READ_MEDIA_AUDIO
        } else {
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return androidx.core.content.ContextCompat.checkSelfPermission(
            applicationContext,
            permission
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    override suspend fun doWork(): Result = traceAsyncSection("SyncWorker.doWork") {
            withContext(Dispatchers.IO) {
                try {
                    val syncModeName =
                            inputData.getString(INPUT_SYNC_MODE) ?: SyncMode.INCREMENTAL.name
                    val syncMode = SyncMode.valueOf(syncModeName)
                    val requestedForceMetadata = inputData.getBoolean(INPUT_FORCE_METADATA, false)
                    val requestedRunMaintenance = inputData.getBoolean(INPUT_RUN_MAINTENANCE, true)
                    // User-facing local syncs (auto-add of a just-downloaded file, foreground
                    // catch-up, pull-to-refresh) opt out of the playback deferral: the user is
                    // waiting to see the new song, and these are cheap maintenance-free delta
                    // scans, so running them during playback costs negligible battery/thermal.
                    val bypassPlaybackDeferral =
                        inputData.getBoolean(INPUT_BYPASS_PLAYBACK_DEFERRAL, false)
                    val userRequested = syncMode != SyncMode.INCREMENTAL ||
                        inputData.getBoolean(INPUT_USER_REQUESTED, false)

                    if (!hasMediaReadPermission()) {
                        Timber.tag(TAG).w(
                            "Skipping sync: media read permission not granted (setup not finished?)"
                        )
                        // Nothing can be read without the permission, so pending changes must not
                        // keep scheduling follow-up syncs.
                        localLibraryChangeTracker.onLocalScanStarted()
                        return@withContext Result.success()
                    }

                    if (
                        shouldDeferSyncForPlayback(
                            mode = syncMode,
                            bypass = bypassPlaybackDeferral,
                            playbackActive = PlaybackActivityTracker.isPlaybackActive,
                            runAttemptCount = runAttemptCount
                        )
                    ) {
                        Timber.tag(TAG).d(
                            "SyncWorker deferring INCREMENTAL sync (playback active, attempt=$runAttemptCount)"
                        )
                        return@withContext Result.retry()
                    }

                    // Another phone's song ids must be gone before this phone's songs are read.
                    transferredLibrary.get().takeOver()

                    Timber.tag(TAG)
                        .i("Starting MediaStore synchronization (Mode: $syncMode, ForceMetadata: $requestedForceMetadata)...")
                    val startTime = System.currentTimeMillis()
                    AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                        type = AdvancedPerformanceDiagnostics.EventTypes.WORKER,
                        name = "sync_worker_start"
                    ) {
                        mapOf(
                            "mode" to syncMode.name,
                            "forceMetadata" to requestedForceMetadata.toString(),
                            "attempt" to runAttemptCount.toString()
                        )
                    }

                    val artistSettings = userPreferencesRepository.getArtistSettings()
                    val albumGrouping = userPreferencesRepository.getLocalAlbumGroupingSettings()
                    val rescanRequired =
                            userPreferencesRepository.artistSettingsRescanRequiredFlow.first()
                    val allowedDirs = userPreferencesRepository.allowedDirectoriesFlow.first()
                    val blockedDirs = userPreferencesRepository.blockedDirectoriesFlow.first()
                    val directoryResolver = DirectoryRuleResolver(allowedDirs, blockedDirs)
                    
                    val lastSyncTimestamp = userPreferencesRepository.getLastSyncTimestamp()
                    // Libraries synced before the accent fix stored titles whose é/ç/à had
                    // been turned into U+FFFD. Incremental syncs only re-read changed files,
                    // so re-read MediaStore once without a cutoff to restore them.
                    val metadataCharsetRepairPending =
                        userPreferencesRepository.getMetadataCharsetRepairVersion() <
                            CURRENT_METADATA_CHARSET_REPAIR_VERSION
                    val embeddedTagScanRequired =
                        userPreferencesRepository.getEmbeddedTagScanVersion() < CURRENT_EMBEDDED_TAG_SCAN_VERSION

                    minSongDurationMs = userPreferencesRepository.getMinSongDuration()

                    Timber.tag(TAG)
                        .d(
                            "$artistSettings, " +
                                "rescanRequired=$rescanRequired, " +
                                "metadataCharsetRepairPending=$metadataCharsetRepairPending"
                        )

                    // Snapshot before the first MediaStore read: a change reported after this
                    // point may be missing from this run and gets a follow-up sync.
                    localLibraryChangeTracker.onLocalScanStarted()

                    // CUE sheets live outside MediaStore, so they are read from the folders the
                    // user linked; their album images are then left to the sheets instead of
                    // being indexed as one long song each.
                    val cueScan = loadCueSheets(directoryResolver)

                    val reconciliation = reconcileWithMediaStore(directoryResolver, cueScan.claimedImagePaths)
                    val cueTracksChanged = localScanCommitMutex.withLock {
                        localSongStore.reconcileCueTracks(cueScan.songs)
                    }
                    songIdMoves.clearCachedCovers()

                    val isFreshInstall = musicDao.getSongCount().first() == 0
                    val syncPlan = buildSyncExecutionPlan(
                        requestedMode = syncMode,
                        requestedForceMetadata = requestedForceMetadata,
                        requestedRunMaintenance = requestedRunMaintenance,
                        rescanRequired = rescanRequired,
                        isFreshInstall = isFreshInstall,
                        embeddedTagScanRequired = embeddedTagScanRequired,
                        albumGroupingChanged = albumGrouping.requiresReindex
                    )

                    // Newly visible and renamed files can retain timestamps older than the last
                    // sync. Read every row for those without forcing unchanged songs through
                    // metadata processing, so a partial album import can recover on the next scan.
                    // The charset repair also reads without a cutoff, but leaves forceProcessAll
                    // alone, so rows whose stored text already matches the newly normalized
                    // MediaStore text are skipped by the per-row comparison.
                    val fetchTimestamp = localFetchTimestampSeconds(
                        plan = syncPlan,
                        hasNewOrMovedFiles = reconciliation.hasNewOrMovedFiles,
                        metadataCharsetRepairPending = metadataCharsetRepairPending,
                        lastSyncTimestampMs = lastSyncTimestamp
                    )

                    if (reconciliation.hasNewOrMovedFiles && !syncPlan.forceProcessAll) {
                        Timber.tag(TAG).i("Reading new and moved MediaStore songs without a timestamp cutoff.")
                    }
                    if (metadataCharsetRepairPending && !syncPlan.forceProcessAll) {
                        Timber.tag(TAG).i(
                            "Re-checking stored metadata text once without a timestamp cutoff (charset repair v$CURRENT_METADATA_CHARSET_REPAIR_VERSION)."
                        )
                    }

                    Timber.tag(TAG)
                        .i("Fetching music from MediaStore (plan=${syncPlan.localScanMode}, since=$fetchTimestamp seconds)...")

                    val scan = scanChangedFiles(
                        changedFiles = findChangedFiles(
                            sinceTimestamp = fetchTimestamp,
                            directoryResolver = directoryResolver,
                            forceProcessAll = syncPlan.forceProcessAll,
                            metadataCharsetRepairPending = metadataCharsetRepairPending,
                            cueScan = cueScan
                        ),
                        plan = syncPlan,
                        artistSettings = artistSettings,
                        albumGrouping = albumGrouping,
                        embeddedTagScanRequired = embeddedTagScanRequired,
                        keepUnchangedAlbumTags = albumGrouping.requiresReindex && !syncPlan.forceMetadata &&
                            !metadataCharsetRepairPending && !embeddedTagScanRequired
                    )
                    if (scan.outcome == LocalScanOutcome.ALBUM_GROUPING_CHANGED) {
                        return@withContext Result.retry()
                    }

                    val consecutivePartialScans = if (scan.skippedCount == 0) {
                        0
                    } else {
                        scanState.getInt(KEY_CONSECUTIVE_PARTIAL_SCANS, 0) + 1
                    }
                    val advanceSyncWatermark = shouldAdvanceSyncWatermark(
                        skippedCount = scan.skippedCount,
                        consecutivePartialScans = consecutivePartialScans
                    )
                    Timber.tag(TAG)
                        .i("Read ${scan.scannedCount} new/modified songs from MediaStore.")

                    if (scan.outcome == LocalScanOutcome.REBUILD_REFUSED) {
                        // Committing a partial REBUILD would replace the library with
                        // only the songs that read cleanly. Keep the stored library and
                        // let WorkManager retry, then give up if the rows stay unreadable.
                        if (shouldRetryPartialRebuild(runAttemptCount)) {
                            Timber.tag(TAG).w(
                                "REBUILD scan skipped ${scan.skippedCount} song(s); " +
                                    "keeping the stored library and retrying (attempt=$runAttemptCount)"
                            )
                            return@withContext Result.retry()
                        }
                        Timber.tag(TAG).e(
                            "REBUILD scan still skipped ${scan.skippedCount} song(s) after " +
                                "$runAttemptCount retries; keeping the stored library"
                        )
                        // Still refresh unified cloud libraries (e.g. after artist-setting changes)
                        // even when a permanently unreadable local file blocked the local rebuild.
                        try {
                            cloudSyncCoordinator.syncUnifiedCloudLibraries()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.tag(TAG).w(e, "Cloud library sync failed after partial rebuild")
                        }
                        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                            type = AdvancedPerformanceDiagnostics.EventTypes.WORKER,
                            name = "sync_worker_failure"
                        ) {
                            mapOf("error" to "partial_rebuild", "skipped" to scan.skippedCount.toString())
                        }
                        return@withContext Result.failure()
                    }

                    if (!completeAlbumGrouping(albumGrouping, markApplied = advanceSyncWatermark)) {
                        return@withContext Result.retry()
                    }

                    val libraryChanged = syncPlan.resetExistingLocalData ||
                        reconciliation.removedSongs || scan.scannedCount > 0 || cueTracksChanged
                    // Also when this run changed nothing: an earlier one can have been stopped
                    // after it stored the song that a deleted one turned into.
                    localSongStore.relinkDeletedSongs()
                    songIdMoves.apply()
                    localSongStore.placeYouTubeSongs()
                    if (libraryChanged) {
                        runCatching {
                            musicDao.runPragma(androidx.sqlite.db.SimpleSQLiteQuery("PRAGMA optimize"))
                        }
                    }
                    localSongStore.forgetLongDeletedSongs(otherUsedIds = songIdMoves.songIdsInSettings())
                    if (!syncPlan.resetExistingLocalData) musicDao.replaceMissingLocalAlbumCovers()

                    if (!advanceSyncWatermark) {
                        scanState.edit()
                            .putInt(KEY_CONSECUTIVE_PARTIAL_SCANS, consecutivePartialScans)
                            .apply()
                        // Songs were skipped: keep the watermark and every one-shot
                        // rescan flag where they are so the next scan re-reads them
                        // instead of leaving their stored rows stale forever.
                        Timber.tag(TAG).w(
                            "Scan skipped ${scan.skippedCount} song(s) " +
                                "(consecutive=$consecutivePartialScans/$MAX_PARTIAL_SCAN_DEFERRALS); " +
                                "not advancing the sync watermark"
                        )
                    } else {
                        scanState.edit().putInt(KEY_CONSECUTIVE_PARTIAL_SCANS, 0).apply()
                        if (scan.skippedCount > 0) {
                            Timber.tag(TAG).w(
                                "Scan skipped ${scan.skippedCount} song(s) for " +
                                    "$consecutivePartialScans consecutive run(s); advancing watermark " +
                                    "and one-shot rescan flags to avoid an endless full-rescan loop"
                            )
                        }
                        if (shouldClearArtistSettingsRescan(rescanRequired, syncPlan.forceProcessAll, isFreshInstall)) {
                            userPreferencesRepository.markArtistSettingsApplied(artistSettings)
                        }

                        userPreferencesRepository.setLastSyncTimestamp(startTime)
                        if (metadataCharsetRepairPending) {
                            userPreferencesRepository.setMetadataCharsetRepairVersion(
                                CURRENT_METADATA_CHARSET_REPAIR_VERSION
                            )
                        }
                        if (embeddedTagScanRequired) {
                            userPreferencesRepository.setEmbeddedTagScanVersion(CURRENT_EMBEDDED_TAG_SCAN_VERSION)
                        }
                    }

                    val endTime = System.currentTimeMillis()
                    Timber.tag(TAG)
                        .i("Synchronization finished successfully in ${endTime - startTime}ms.")

                    // Diagnostics: record scan duration + how many songs were processed this run,
                    // so the performance report can attribute lag to scanning.
                    PerformanceMetrics.recordTiming(
                        PerformanceMetrics.Timings.FULL_SCAN,
                        endTime - startTime
                    )
                    PerformanceMetrics.increment(PerformanceMetrics.Counters.SCAN_RUNS)
                    PerformanceMetrics.increment(
                        PerformanceMetrics.Counters.SONGS_SCANNED,
                        scan.scannedCount.toLong()
                    )

                    // Artist folders are looked up again only when there is a reason to: the artist
                    // list reloads with them.
                    if (libraryChanged || userRequested) artistImageRepository.clearCache()

                    val totalSongs = musicDao.getSongCount().first()
                    if (!syncPlan.runMaintenance) {
                        Timber.tag(TAG).d("Skipping library maintenance phases for local-only sync.")
                        AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                            type = AdvancedPerformanceDiagnostics.EventTypes.WORKER,
                            name = "sync_worker_success"
                        ) {
                            mapOf(
                                "mode" to syncMode.name,
                                "durationMs" to (System.currentTimeMillis() - startTime).toString(),
                                "totalSongs" to totalSongs.toString()
                            )
                        }
                        return@withContext Result.success(
                            workDataOf(OUTPUT_TOTAL_SONGS to totalSongs)
                        )
                    }

                    val autoScanLrc = userPreferencesRepository.autoScanLrcFilesFlow.first()
                    if (autoScanLrc) {
                        Timber.tag(TAG)
                            .i("Auto-scan LRC files enabled. Starting scan phase in chunks...")

                        val mediaStoreSongIds = musicDao.getAllMediaStoreSongIds()
                        val totalToScan = mediaStoreSongIds.size
                        var totalScannedCount = 0

                        mediaStoreSongIds.chunked(900).forEach { idBatch ->
                            val batchEntities = musicDao.getSongsByIdsForSync(idBatch)
                            val batchSongs =
                                    batchEntities.map { entity ->
                                        Song(
                                                id = entity.id.toString(),
                                                title = entity.title,
                                                artist = entity.artistName,
                                                artistId = entity.artistId,
                                                album = entity.albumName,
                                                albumId = entity.albumId,
                                                path = entity.filePath,
                                                contentUriString = entity.contentUriString,
                                                albumArtUriString = entity.albumArtUriString,
                                                duration = entity.duration,
                                                lyrics = entity.lyrics,
                                                dateAdded = entity.dateAdded,
                                                trackNumber = entity.trackNumber,
                                                year = entity.year,
                                                mimeType = entity.mimeType,
                                                bitrate = entity.bitrate,
                                                sampleRate = entity.sampleRate
                                        )
                                    }

                            val batchScannedCount =
                                    lyricsRepository.scanAndAssignLocalLrcFiles(batchSongs) {
                                            current,
                                            total ->
                                        val overallCurrent = totalScannedCount + current
                                        setProgress(
                                                workDataOf(
                                                        PROGRESS_CURRENT to overallCurrent,
                                                        PROGRESS_TOTAL to totalToScan,
                                                        PROGRESS_PHASE to
                                                                SyncProgress.SyncPhase.SCANNING_LRC
                                                                        .ordinal
                                                )
                                        )
                                    }
                            totalScannedCount += idBatch.size
                            Timber.tag(TAG).d(
                                    "LRC Scan: Processed batch of ${idBatch.size}, total assigned so far: $batchScannedCount"
                            )
                        }

                        Timber.tag(TAG).i("LRC Scan finished for $totalToScan songs.")
                    }

                    setProgress(
                        workDataOf(
                            PROGRESS_PHASE to SyncProgress.SyncPhase.CLEANING_CACHE.ordinal
                        )
                    )
                    val allSongIds = musicDao.getAllSongIds().toSet()
                    AlbumArtCacheManager.cleanOrphanedCacheFiles(applicationContext, allSongIds)
                    colorSchemeProcessor.get().deleteUnusedSchemes()
                    artistImageRepository.deleteUnusedCustomImages()

                    if (cloudSyncCoordinator.needsActiveCloudSync) {
                        setProgress(
                            workDataOf(
                                PROGRESS_PHASE to SyncProgress.SyncPhase.SYNCING_CLOUD.ordinal
                            )
                        )
                    }

                    cloudSyncCoordinator.syncUnifiedCloudLibraries()

                    val finalTotalSongs = musicDao.getSongCount().first()

                    AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                        type = AdvancedPerformanceDiagnostics.EventTypes.WORKER,
                        name = "sync_worker_success"
                    ) {
                        mapOf(
                            "mode" to syncMode.name,
                            "durationMs" to (System.currentTimeMillis() - startTime).toString(),
                            "totalSongs" to finalTotalSongs.toString()
                        )
                    }
                    Result.success(workDataOf(OUTPUT_TOTAL_SONGS to finalTotalSongs))
                } catch (e: CancellationException) {
                    // WorkManager stopped/replaced this run; that is not a sync failure and
                    // must not surface the "library sync failed" toast.
                    throw e
                } catch (e: Exception) {
                    Timber.tag(TAG).e(e, "Error during MediaStore synchronization")
                    AdvancedPerformanceDiagnostics.recordEventIfEnabled(
                        type = AdvancedPerformanceDiagnostics.EventTypes.WORKER,
                        name = "sync_worker_failure"
                    ) {
                        mapOf("error" to (e.message ?: e.javaClass.simpleName))
                    }
                    Result.failure()
                }
            }
    }

    /** What comparing the library with the files in MediaStore showed. */
    private data class Reconciliation(val removedSongs: Boolean, val hasNewOrMovedFiles: Boolean)

    /**
     * Takes songs out of the library whose files are gone or hidden, before the scan that reads
     * new and changed files. The likes, lyrics and plays of these songs are kept, see
     * [LocalSongStore]. Holds the commit lock, because the periodic maintenance run can overlap
     * with another sync and both must not move the same song.
     */
    private suspend fun reconcileWithMediaStore(
        directoryResolver: DirectoryRuleResolver,
        claimedImagePaths: Set<String>
    ): Reconciliation = localScanCommitMutex.withLock {
        val (selection, selectionArgs) = buildLocalAudioSelection(minSongDurationMs)
        val matching = readMediaStoreFiles(selection, selectionArgs)
        val visible = matching.files.filterValues { file ->
            val parent = file.path?.let { File(it).parent }
            file.path !in claimedImagePaths && (parent == null || !directoryResolver.isBlocked(parent))
        }
        val library = localSongStore.getLibraryFiles()
        val libraryById = library.associateBy { it.id }
        fun hasNewOrMovedFiles(hiddenIds: Set<Long>) = visible.values.any { file ->
            val stored = libraryById[file.id]
            if (stored == null) file.id !in hiddenIds else file.path != null && file.path != stored.filePath
        }

        val removed = localSongStore.getRemovedSongs()
        val everySongHasItsFile = library.all { song ->
            visible[song.id]?.let { it.path == null || it.path == song.filePath } == true
        }
        if (everySongHasItsFile && removed.isEmpty()) {
            return@withLock Reconciliation(false, hasNewOrMovedFiles(localSongStore.getHiddenSongIds()))
        }

        // An incomplete snapshot can't tell a deleted file from a row whose ID could not be read.
        val all = if (matching.complete) readMediaStoreFiles(selection = null, selectionArgs = null) else matching
        if (!all.complete) {
            Timber.tag(TAG).w("MediaStore ID snapshot incomplete; skipping deleted-song cleanup this run")
            return@withLock Reconciliation(false, hasNewOrMovedFiles(localSongStore.getHiddenSongIds()))
        }

        val mountedVolumes = HashMap<String, Boolean>()
        val changes = findLocalSongChanges(
            library = library,
            removed = removed,
            visibleIds = visible.keys,
            files = all.files,
            isGone = { path ->
                // "/storage/ABCD-1234" or "/storage/emulated": enough to tell volumes apart.
                val volume = path.split('/', limit = 4).take(3).joinToString("/")
                mountedVolumes.getOrPut(volume) { isOnMountedVolume(File(path)) } && isFileGone(path)
            }
        )
        if (changes.isEmpty) {
            return@withLock Reconciliation(false, hasNewOrMovedFiles(localSongStore.getHiddenSongIds()))
        }

        Timber.tag(TAG).i(
            "Local songs without their file: ${changes.hiddenIds.size} hidden, " +
                "${changes.deletedIds.size} deleted, ${changes.newIds.size} with a new id"
        )
        reportProgress(
            current = 0,
            total = changes.hiddenIds.size + changes.deletedIds.size,
            phase = SyncProgress.SyncPhase.SAVING_TO_DATABASE
        )
        localSongStore.applyChanges(changes)
        Reconciliation(
            removedSongs = changes.hiddenIds.isNotEmpty() || changes.deletedIds.isNotEmpty(),
            // Read after the changes, which gave hidden songs the new ids of their files.
            hasNewOrMovedFiles = hasNewOrMovedFiles(localSongStore.getHiddenSongIds())
        )
    }

    /**
     * [newAlbumIds] has the albums that songs of an album went to. Once the last song has left,
     * what the user chose for the album follows them, and it is taken out of the map.
     */
    private suspend fun moveAlbumPreferences(newAlbumIds: MutableMap<Long, MutableSet<Long>>) {
        if (newAlbumIds.isEmpty()) return
        val remainingIds = newAlbumIds.keys.chunked(500)
            .flatMapTo(HashSet()) { musicDao.getAlbumIdsOfOwnSongs(it) }
        val leftAlbums = newAlbumIds.filterKeys { it !in remainingIds }
        if (leftAlbums.isEmpty()) return
        mixPreferences.get().moveExcludedAlbums(leftAlbums)
        userPreferencesRepository.movePinnedAlbums(leftAlbums)
        leftAlbums.keys.forEach { newAlbumIds.remove(it) }
    }

    private suspend fun reportProgress(current: Int, total: Int, phase: SyncProgress.SyncPhase) {
        setProgress(
            workDataOf(
                PROGRESS_CURRENT to current,
                PROGRESS_TOTAL to total,
                PROGRESS_PHASE to phase.ordinal
            )
        )
    }

    /**
     * Shows a long scan as a notification and keeps it running in the foreground: background work
     * is stopped after ten minutes, which a first scan of a large library can exceed. Android may
     * refuse that while the app is in the background; the scan then goes on as background work.
     */
    private suspend fun showScanNotification(current: Int, total: Int) {
        val now = SystemClock.elapsedRealtime()
        if (total < LONG_SCAN_SONG_COUNT || notificationRefused || now - lastNotificationMs < NOTIFICATION_INTERVAL_MS) return
        lastNotificationMs = now
        try {
            setForeground(LibraryScanNotification.foregroundInfo(applicationContext, current, total))
        } catch (e: IllegalStateException) {
            Timber.tag(TAG).w(e, "Could not move the scan to the foreground")
            notificationRefused = true
        }
    }

    private suspend fun commitLocalScan(
        indexedSongs: IndexedSongs,
        rebuild: Boolean,
        albumGrouping: LocalAlbumGroupingSettings
    ): Boolean = localScanCommitMutex.withLock {
        if (userPreferencesRepository.getLocalAlbumGroupingSettings().indexVersion != albumGrouping.indexVersion) {
            return@withLock false
        }
        val (songs, albums, artists, crossRefs) = indexedSongs
        if (rebuild) {
            musicDao.rebuildLocalMusicDataWithCrossRefs(songs, albums, artists, crossRefs)
        } else {
            musicDao.incrementalSyncMusicData(songs, albums, artists, crossRefs, deletedSongIds = emptyList())
        }
        true
    }

    /** Returns false when the album grouping setting changed after the scan read it. */
    private suspend fun completeAlbumGrouping(
        albumGrouping: LocalAlbumGroupingSettings,
        markApplied: Boolean
    ): Boolean = localScanCommitMutex.withLock {
        if (userPreferencesRepository.getLocalAlbumGroupingSettings().indexVersion != albumGrouping.indexVersion) {
            return@withLock false
        }
        if (albumGrouping.requiresReindex && markApplied) {
            userPreferencesRepository.markLocalAlbumGroupingApplied(albumGrouping.indexVersion)
        }
        true
    }

    private enum class LocalScanOutcome {
        STORED,

        /** A REBUILD could not read every song; the stored library was left alone. */
        REBUILD_REFUSED,

        /** The album grouping setting changed during the scan, which has to start over. */
        ALBUM_GROUPING_CHANGED
    }

    private data class LocalScanResult(val outcome: LocalScanOutcome, val scannedCount: Int, val skippedCount: Int)

    /**
     * Reads [changedFiles] and stores their songs. This happens in batches, so a first scan fills
     * the library as it goes, and one that is interrupted continues where it stopped. A REBUILD
     * replaces the library and therefore stores everything at once, after every file was read.
     */
    private suspend fun scanChangedFiles(
        changedFiles: ChangedFiles,
        plan: SyncExecutionPlan,
        artistSettings: ArtistSettings,
        albumGrouping: LocalAlbumGroupingSettings,
        embeddedTagScanRequired: Boolean,
        keepUnchangedAlbumTags: Boolean
    ): LocalScanResult {
        val rebuild = plan.resetExistingLocalData
        // Regrouping has to see every song in one go, so that scan always starts over.
        val scanKey = if (plan.forceProcessAll && !rebuild && !albumGrouping.requiresReindex) {
            listOf(
                if (plan.requestedMode == SyncMode.INCREMENTAL) "" else id.toString(),
                plan.forceMetadata,
                artistSettings,
                albumGrouping.indexVersion,
                CURRENT_EMBEDDED_TAG_SCAN_VERSION,
                CURRENT_METADATA_CHARSET_REPAIR_VERSION
            ).joinToString("|")
        } else {
            null
        }
        val sorted = changedFiles.songs.sortedWith(SCAN_ORDER)
        val songs = if (scanKey == null) sorted else withoutSongsStoredByInterruptedScan(sorted, scanKey)
        val batches = if (rebuild) listOf(songs) else scanBatches(songs)

        val processed = AtomicInteger(0)
        var scannedCount = 0
        var skippedCount = changedFiles.skippedRowCount
        val newAlbumIds = HashMap<Long, MutableSet<Long>>()
        fun result(outcome: LocalScanOutcome) = LocalScanResult(outcome, scannedCount, skippedCount)

        if (songs.isNotEmpty()) {
            reportProgress(0, songs.size, SyncProgress.SyncPhase.PROCESSING_FILES)
            showScanNotification(0, songs.size)
        }
        val indexer = if (batches.isEmpty()) null else LocalScanIndexer.create(
            musicDao = musicDao,
            artistDelimiters = artistSettings.delimiters,
            wordDelimiters = artistSettings.wordDelimiters,
            extractFromTitle = artistSettings.extractFromTitle,
            groupByAlbumArtist = artistSettings.groupByAlbumArtist,
            albumGrouping = albumGrouping,
            rebuild = rebuild
        )
        for (batch in batches) {
            val scanned = readSongs(
                files = batch,
                rebuild = rebuild,
                deepScan = plan.forceMetadata,
                embeddedTagScanRequired = embeddedTagScanRequired,
                keepUnchangedAlbumTags = keepUnchangedAlbumTags
            ) {
                val count = processed.incrementAndGet()
                if (count % PROGRESS_BATCH_SIZE == 0 || count == songs.size) {
                    reportProgress(count, songs.size, SyncProgress.SyncPhase.PROCESSING_FILES)
                    showScanNotification(count, songs.size)
                }
            }
            scannedCount += scanned.size
            skippedCount += batch.size - scanned.size
            if (!canCommitLocalScan(rebuild, skippedCount)) return result(LocalScanOutcome.REBUILD_REFUSED)
            if (rebuild) reportProgress(0, scanned.size, SyncProgress.SyncPhase.SAVING_TO_DATABASE)
            if (indexer != null && (rebuild || scanned.isNotEmpty())) {
                val indexed = indexer.index(scanned)
                if (!commitLocalScan(indexed, rebuild, albumGrouping)) {
                    return result(LocalScanOutcome.ALBUM_GROUPING_CHANGED)
                }
                scanned.forEachIndexed { index, song ->
                    val oldAlbumId = song.previousAlbumId
                    val newAlbumId = indexed.songs[index].albumId
                    if (oldAlbumId != null && oldAlbumId != newAlbumId) {
                        newAlbumIds.getOrPut(oldAlbumId) { HashSet() } += newAlbumId
                    }
                }
                moveAlbumPreferences(newAlbumIds)
            }
            // A skipped song has to be read again, so the scan can't continue behind it.
            if (scanKey != null && skippedCount == 0) {
                scanState.edit()
                    .putString(KEY_INTERRUPTED_SCAN, scanKey)
                    .putLong(KEY_INTERRUPTED_SCAN_ALBUM, batch.last().albumId)
                    .putLong(KEY_INTERRUPTED_SCAN_SONG, batch.last().id)
                    .apply()
            }
        }
        scanState.edit()
            .remove(KEY_INTERRUPTED_SCAN)
            .remove(KEY_INTERRUPTED_SCAN_ALBUM)
            .remove(KEY_INTERRUPTED_SCAN_SONG)
            .apply()
        return result(LocalScanOutcome.STORED)
    }

    /**
     * [songs], in [SCAN_ORDER], without those that an interrupted scan of the same kind already
     * read and stored, unless their file changed since.
     */
    private suspend fun withoutSongsStoredByInterruptedScan(
        songs: List<RawSongData>,
        scanKey: String
    ): List<RawSongData> {
        if (scanState.getString(KEY_INTERRUPTED_SCAN, null) != scanKey) return songs
        val lastAlbumId = scanState.getLong(KEY_INTERRUPTED_SCAN_ALBUM, 0L)
        val lastSongId = scanState.getLong(KEY_INTERRUPTED_SCAN_SONG, 0L)
        val (done, left) = songs.partition {
            it.albumId < lastAlbumId || (it.albumId == lastAlbumId && it.id <= lastSongId)
        }
        Timber.tag(TAG).i("Continuing an interrupted scan after ${done.size} of ${songs.size} songs")
        return withoutUnchangedSongs(done, metadataCharsetRepairPending = false) + left
    }

    private suspend fun withoutUnchangedSongs(
        songs: List<RawSongData>,
        metadataCharsetRepairPending: Boolean
    ): List<RawSongData> = songs.chunked(500).flatMap { batch ->
        val storedById = musicDao.getSongsByIdsListSimple(batch.map { it.id }).associateBy { it.id }
        batch.filterNot { raw -> isSongUnchanged(raw, storedById[raw.id], metadataCharsetRepairPending) }
    }

    /**
     * Fetches a map of Song ID -> Genre Name using the MediaStore.Audio.Genres table. This is
     * necessary because the GENRE column in MediaStore.Audio.Media is not reliably available or
     * populated on all Android versions (especially pre-API 30).
     * 
     * Optimized: 
     * 1. Caches results for 1 hour to avoid refetching on incremental syncs
     * 2. Fetches all genres first, then queries members in parallel with controlled concurrency
     */
    private suspend fun fetchGenreMap(forceRefresh: Boolean = false): Map<Long, String> = coroutineScope {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return@coroutineScope emptyMap()
        }

        val now = System.currentTimeMillis()
        val cacheAge = now - genreMapCacheTimestamp
        if (!forceRefresh && genreMapCache.isNotEmpty() && cacheAge < GENRE_CACHE_TTL_MS) {
            Timber.tag(TAG).d("Using cached genre map (${genreMapCache.size} entries, age: ${cacheAge/1000}s)")
            return@coroutineScope genreMapCache
        }
        
        val genreMap = ConcurrentHashMap<Long, String>()
        val genreProjection = arrayOf(MediaStore.Audio.Genres._ID, MediaStore.Audio.Genres.NAME)
        
        val querySemaphore = Semaphore(4)

        try {
            val genres = mutableListOf<Pair<Long, String>>()
            
            contentResolver.query(
                            MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
                            genreProjection,
                            null,
                            null,
                            null
                    )
                    ?.use { cursor ->
                        val idCol = cursor.getColumnIndex(MediaStore.Audio.Genres._ID)
                        val nameCol = cursor.getColumnIndex(MediaStore.Audio.Genres.NAME)

                        if (idCol >= 0 && nameCol >= 0) {
                            while (cursor.moveToNext()) {
                                val genreId = cursor.getLong(idCol)
                                val genreName = cursor.getString(nameCol)

                                if (!genreName.isNullOrBlank() &&
                                                !genreName.equals("unknown", ignoreCase = true)
                                ) {
                                    genres.add(genreId to genreName)
                                }
                            }
                        }
                    }
            
            genres.map { (genreId, genreName) ->
                async(Dispatchers.IO) {
                    querySemaphore.withPermit {
                        val membersUri =
                                MediaStore.Audio.Genres.Members.getContentUri(
                                        "external",
                                        genreId
                                )
                        val membersProjection =
                                arrayOf(MediaStore.Audio.Genres.Members.AUDIO_ID)

                        contentResolver.query(
                                        membersUri,
                                        membersProjection,
                                        null,
                                        null,
                                        null
                                )
                                ?.use { membersCursor ->
                                    val audioIdCol =
                                            membersCursor.getColumnIndex(
                                                    MediaStore.Audio.Genres.Members.AUDIO_ID
                                            )
                                    if (audioIdCol >= 0) {
                                        while (membersCursor.moveToNext()) {
                                            val audioId = membersCursor.getLong(audioIdCol)
                                            genreMap[audioId] = genreName
                                        }
                                    }
                                }
                    }
                }
            }.awaitAll()
            
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Error fetching genre map")
        }
        
        if (genreMap.isNotEmpty()) {
            genreMapCache = genreMap.toMap()
            genreMapCacheTimestamp = System.currentTimeMillis()
            Timber.tag(TAG).d("Genre map cache updated with ${genreMap.size} entries")
        }
        
        genreMap
    }

    /** Files to read, plus how many rows MediaStore could not hand over. */
    private data class ChangedFiles(val songs: List<RawSongData>, val skippedRowCount: Int)

    /** Reads the linked CUE folders; a failure must not stop the MediaStore scan. */
    private suspend fun loadCueSheets(directoryResolver: DirectoryRuleResolver): CueScanResult {
        return try {
            val folders = cueFoldersPreferences.folders()
            if (folders.isEmpty()) return CueScanResult.EMPTY
            cueLibraryScanner.scan(
                treeUris = folders,
                isBlocked = { path -> directoryResolver.isBlocked(path) }
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to read CUE sheets; images stay indexed as ordinary songs")
            CueScanResult.EMPTY
        }
    }

    private suspend fun findChangedFiles(
            sinceTimestamp: Long,
            directoryResolver: DirectoryRuleResolver,
            forceProcessAll: Boolean,
            metadataCharsetRepairPending: Boolean,
            cueScan: CueScanResult
    ): ChangedFiles = traceAsyncSection("SyncWorker.findChangedFiles") {
        val projectionList = mutableListOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ARTIST_ID,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.ALBUM_ARTIST,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.MIME_TYPE,
                MediaStore.Audio.Media.TRACK,
                MediaStore.Audio.Media.YEAR,
                MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.DATE_MODIFIED
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            projectionList.add(MediaStore.Audio.Media.GENRE)
        }

        val projection = projectionList.toTypedArray()

        val (baseSelection, baseArgs) = buildLocalAudioSelection(minSongDurationMs)
        val selectionBuilder = StringBuilder(baseSelection)
        val selectionArgsList = baseArgs.toMutableList()

        if (sinceTimestamp > 0) {
            selectionBuilder.append(
                    " AND (${MediaStore.Audio.Media.DATE_MODIFIED} > ? OR ${MediaStore.Audio.Media.DATE_ADDED} > ?)"
            )
            selectionArgsList.add(sinceTimestamp.toString())
            selectionArgsList.add(sinceTimestamp.toString())
        }

        val selection = selectionBuilder.toString()
        val selectionArgs = selectionArgsList.toTypedArray()

        val rawDataList = mutableListOf<RawSongData>()
        var skippedRowCount = 0

        contentResolver.query(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        projection,
                        selection,
                        selectionArgs,
                        null
                )
                ?.use { cursor ->
                    reportProgress(0, cursor.count, SyncProgress.SyncPhase.FETCHING_MEDIASTORE)

                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val artistIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST_ID)
                    val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                    val albumArtistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST)
                    val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                    val mimeTypeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                    val trackCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                    val yearCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
                    val dateAddedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
                    val dateModifiedCol =
                            cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                    val genreCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
                    } else -1

                    while (cursor.moveToNext()) {
                        try {
                            val data = cursor.getString(dataCol) ?: continue
                            val lastSlash = data.lastIndexOf('/')
                            val normalizedParent = if (lastSlash > 0) data.substring(0, lastSlash) else ""
                            if (normalizedParent.isNotEmpty() && directoryResolver.isBlocked(normalizedParent)) {
                                continue
                            }
                            // An album image owned by a CUE sheet is exposed as its tracks instead.
                            if (data in cueScan.claimedImagePaths) continue

                            rawDataList.add(
                                RawSongData(
                                        id = cursor.getLong(idCol),
                                        albumId = cursor.getLong(albumIdCol),
                                        artistId = cursor.getLong(artistIdCol),
                                        filePath = data,
                                        parentDir = normalizedParent,
                                        mimeType = if (mimeTypeCol >= 0) cursor.getString(mimeTypeCol) else null,
                                        title =
                                                cursor.getString(titleCol)
                                                        .normalizeMetadataTextOrEmpty()
                                                        .ifEmpty { "Unknown Title" },
                                        artist =
                                                cursor.getString(artistCol)
                                                        .normalizeMetadataTextOrEmpty()
                                                        .ifEmpty { "Unknown Artist" },
                                        album =
                                                cursor.getString(albumCol)
                                                        .normalizeMetadataTextOrEmpty()
                                                        .ifEmpty { "Unknown Album" },
                                        albumArtist =
                                                if (albumArtistCol >= 0)
                                                        cursor.getString(albumArtistCol)
                                                                ?.normalizeMetadataTextOrEmpty()
                                                                ?.takeIf { it.isNotBlank() }
                                                else null,
                                        duration = cursor.getLong(durationCol),
                                        trackNumber = cursor.getInt(trackCol) % 1000,
                                        discNumber = (cursor.getInt(trackCol) / 1000).takeIf { it > 0 },
                                        year = cursor.getInt(yearCol),
                                        dateAdded = cursor.getLong(dateAddedCol),
                                        dateModified = cursor.getLong(dateModifiedCol),
                                        genre = if (genreCol >= 0) cursor.getString(genreCol) else null
                                )
                            )
                        } catch (e: Exception) {
                            // One unreadable MediaStore row (corrupt values, a provider
                            // hiccup on that row) must not abort the whole sync. It is
                            // counted as skipped so the caller neither rebuilds over it
                            // nor advances the watermark past it.
                            skippedRowCount++
                            Timber.tag(TAG).w(e, "Skipping unreadable MediaStore audio row")
                        }
                    }
                } ?: error("Unable to query MediaStore audio")

        // CUE tracks are checked against the stored rows like every other file, by what the sheet
        // says about them too: see isSongUnchanged.
        rawDataList.addAll(cueScan.songs)
        val hiddenIds = localSongStore.getHiddenSongIds()
        if (hiddenIds.isNotEmpty()) rawDataList.removeAll { it.id in hiddenIds }
        val songs = if (forceProcessAll) {
            rawDataList
        } else {
            withoutUnchangedSongs(rawDataList, metadataCharsetRepairPending)
        }
        Timber.tag(TAG).i(
            "MediaStore raw=${rawDataList.size}, songsToProcess=${songs.size}, forceProcessAll=$forceProcessAll"
        )
        ChangedFiles(songs, skippedRowCount)
    }

    /** Reads the tags of [files] and merges them with the stored songs. Files that fail are left out. */
    private suspend fun readSongs(
            files: List<RawSongData>,
            rebuild: Boolean,
            deepScan: Boolean,
            embeddedTagScanRequired: Boolean,
            keepUnchangedAlbumTags: Boolean,
            onProcessed: suspend () -> Unit
    ): List<ScannedSong> = traceAsyncSection("SyncWorker.readSongs") {
        val genreMap = fetchGenreMap()
        val songs = ArrayList<ScannedSong>(files.size)
        for (batch in files.chunked(200)) {
            val ids = batch.map { it.id }
            val existingMap = if (rebuild) emptyMap() else musicDao.getSongsByIdsForSync(ids).associateBy { it.id }
            // A single file that throws while processing (unreadable, corrupt metadata,
            // artwork cache error) is skipped and logged; the rest of the library still
            // syncs instead of the whole run ending in Result.failure().
            val batchResults = mapConcurrentlySkippingFailures(
                items = batch,
                concurrencyLimit = 4,
                onFailure = { raw, e ->
                    Timber.tag(TAG).w(
                        e,
                        "Skipping song that failed to process: id=${raw.id} path=${raw.filePath}"
                    )
                    onProcessed()
                }
            ) { raw ->
                val localSong = existingMap[raw.id]
                val fileUnchanged = localSong != null &&
                    localSong.mediaStoreDateModified == raw.dateModified &&
                    localSong.duration == raw.duration &&
                    localSong.filePath == raw.filePath
                val scanned =
                    processSongData(
                        raw = raw,
                        genreMap = genreMap,
                        deepScan = deepScan,
                        forceEmbeddedTagRead = embeddedTagScanRequired,
                        forceAlbumArtRefresh = deepScan || (localSong != null && !fileUnchanged),
                        storedAudio = localSong
                            ?.takeIf { fileUnchanged && raw.dateModified > 0 }
                            ?.let { AudioMeta(it.mimeType, it.bitrate, it.sampleRate) }
                    )

                onProcessed()
                if (localSong == null) {
                    scanned
                } else {
                    scanned.mergedWithStored(
                        stored = localSong,
                        keepStoredAlbumTags = keepUnchangedAlbumTags &&
                            !scanned.readEmbeddedTags && raw.dateModified > 0 && fileUnchanged
                    )
                }
            }
            songs.addAll(batchResults)
        }
        songs
    }

    /**
     * Process a single song's raw data into a SongEntity. This is the CPU/IO intensive work that
     * benefits from parallelization. [storedAudio] has the stored values of a file that didn't
     * change since, which don't have to be read again.
     */
    private suspend fun processSongData(
            raw: RawSongData,
            genreMap: Map<Long, String>,
            deepScan: Boolean,
            forceEmbeddedTagRead: Boolean,
            forceAlbumArtRefresh: Boolean,
            storedAudio: AudioMeta?
    ): ScannedSong {
        // A CUE track plays from its album image, so its content URI names the image's row.
        val contentUriString =
                ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        raw.cueImageId ?: raw.id
                ).toString()

        // Scan-time artwork resolution is intentionally lightweight: it never extracts
        // embedded art (that can allocate a multi-MB ByteArray per song). The stable lazy
        // URI is stored and the image-loading path extracts/caches artwork on demand.
        // Artwork/audio-metadata enrichment is best-effort per file: a failure here keeps
        // the song with its MediaStore values instead of dropping it (or the whole sync).
        val albumArtUriString = try {
            AlbumArtUtils.getAlbumArtUriForLibraryScan(
                applicationContext,
                raw.id,
                raw.filePath,
                forceAlbumArtRefresh
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to resolve album art for ${raw.filePath}")
            null
        }
        val audioMetadata = try {
            when {
                deepScan -> getAudioMetadata(musicDao, raw.id, raw.filePath, true)
                storedAudio?.bitrate != null && storedAudio.sampleRate != null -> storedAudio
                else -> readTagLibAudioMeta(raw.filePath)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to read audio metadata for ${raw.filePath}")
            null
        }

        var title = raw.title
        var artist = raw.artist
        var artistValues = listOf(raw.artist)
        var album = raw.album
        var albumArtist = resolveAlbumArtist(
            rawAlbumArtist = raw.albumArtist,
            metadataAlbumArtist = null
        )
        var trackNumber = raw.trackNumber
        var discNumber = raw.discNumber
        var year = raw.year
        var genre: String? = genreMap[raw.id] ?: raw.genre
        var embeddedLyrics: String? = null
        var readEmbeddedTags = false
        var isExplicit = false
        var mbRecordingId: String? = null
        var mbReleaseId: String? = null
        var mbArtistId: String? = null

        // A CUE track's tags come from the sheet, not from the album image's embedded tags.
        val isCueTrack = raw.cueStartMs != null && raw.cueEndMs != null
        val shouldAugmentMetadata = !isCueTrack && shouldReadEmbeddedMetadata(
            filePath = raw.filePath,
            deepScan = deepScan || forceEmbeddedTagRead,
            rawArtist = raw.artist,
            rawAlbum = raw.album
        )

        if (shouldAugmentMetadata) {
            val file = java.io.File(raw.filePath)
            try {
                if (file.exists()) {
                    AudioMetadataReader.read(
                        file = file,
                        readArtwork = false,
                        readAudioProperties = false
                    )?.let { meta ->
                        readEmbeddedTags = true
                        embeddedLyrics = meta.lyrics
                        if (!meta.title.isNullOrBlank()) title = meta.title
                        if (meta.artists.isNotEmpty()) {
                            artist = meta.artists.first()
                            // Embedded fields are the authoritative physical ARTIST values here.
                            // Adding MediaStore's flattened display value can create a spurious
                            // extra artist when the platform joined repeated tags itself.
                            artistValues = normalizeArtistMetadataValues(meta.artists)
                        } else if (!meta.artist.isNullOrBlank()) {
                            artist = meta.artist
                            artistValues = normalizeArtistMetadataValues(listOf(meta.artist))
                        }
                        if (!meta.album.isNullOrBlank()) album = meta.album
                        albumArtist = resolveAlbumArtist(
                            rawAlbumArtist = albumArtist,
                            metadataAlbumArtist = meta.albumArtist
                        )
                        if (!meta.genre.isNullOrBlank()) genre = meta.genre
                        if (meta.trackNumber != null) trackNumber = meta.trackNumber
                        if (meta.discNumber != null) discNumber = meta.discNumber
                        if (meta.year != null) year = meta.year
                        isExplicit = meta.isExplicit
                        if (meta.mbRecordingId != null) {
                            mbRecordingId = meta.mbRecordingId
                            mbReleaseId = meta.mbReleaseId
                            mbArtistId = meta.mbArtistId
                        }
                    }
                }
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Failed to read metadata via TagLib for ${raw.filePath}")
            }
        }

        // MediaStore doesn't know this mark, and M4A files are otherwise read without their tags.
        val readsMp4Tag = !isCueTrack && !readEmbeddedTags && ExplicitTag.isMp4(raw.filePath)
        if (readsMp4Tag) isExplicit = ExplicitTag.isInMp4(File(raw.filePath))

        return ScannedSong(
            entity = raw.toSongEntity(contentUriString, albumArtUriString).copy(
                title = title,
                artistName = artist,
                albumArtist = albumArtist,
                albumName = album,
                genre = genre,
                lyrics = embeddedLyrics,
                trackNumber = trackNumber,
                discNumber = discNumber,
                isExplicit = isExplicit,
                year = year,
                mimeType = audioMetadata?.mimeType ?: storedAudio?.mimeType ?: raw.mimeType,
                sampleRate = audioMetadata?.sampleRate ?: storedAudio?.sampleRate,
                bitrate = audioMetadata?.bitrate ?: storedAudio?.bitrate,
                mbRecordingId = mbRecordingId,
                mbReleaseId = mbReleaseId,
                mbArtistId = mbArtistId
            ),
            artistValues = artistValues,
            readEmbeddedTags = readEmbeddedTags,
            mediaStoreAlbum = raw.album,
            readExplicitTag = readEmbeddedTags || readsMp4Tag
        )
    }

    /** The audio files MediaStore lists, by ID, and whether every row's ID could be read. */
    private data class MediaStoreSnapshot(val files: Map<Long, MediaStoreFile>, val complete: Boolean)

    private fun readMediaStoreFiles(selection: String?, selectionArgs: Array<String>?): MediaStoreSnapshot {
        val files = HashMap<Long, MediaStoreFile>()
        var complete = true
        contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.DURATION
            ),
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val dateAddedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while (cursor.moveToNext()) {
                val id = try {
                    cursor.getLong(idCol)
                } catch (e: Exception) {
                    complete = false
                    Timber.tag(TAG).w(e, "Skipping MediaStore audio row with unreadable id")
                    continue
                }
                files[id] = try {
                    MediaStoreFile(
                        id = id,
                        path = cursor.getString(dataCol),
                        dateAdded = cursor.getLong(dateAddedCol),
                        duration = cursor.getLong(durationCol)
                    )
                } catch (e: Exception) {
                    // The file is there all the same: leaving it out would take its song for deleted.
                    Timber.tag(TAG).w(e, "Keeping MediaStore id $id with unreadable details")
                    MediaStoreFile(id = id, path = null, dateAdded = 0L, duration = 0L)
                }
            }
        } ?: error("Unable to query MediaStore audio IDs")
        return MediaStoreSnapshot(files, complete)
    }

    companion object {
        const val WORK_NAME = "com.pixel.player.data.worker.SyncWorker"
        const val PERIODIC_MAINTENANCE_WORK_NAME =
            "com.pixel.player.data.worker.SyncWorker.PeriodicMaintenance"
        private const val TAG = "SyncWorker"
        private val localScanCommitMutex = Mutex()
        const val INPUT_FORCE_METADATA = "input_force_metadata"
        const val INPUT_RUN_MAINTENANCE = "input_run_maintenance"
        const val INPUT_SYNC_MODE = "input_sync_mode"
        // When true, an INCREMENTAL sync ignores the "defer while playback active"
        // gate. Set for user-facing local delta scans so a just-downloaded song
        // still lands in the library immediately while the user is listening.
        const val INPUT_BYPASS_PLAYBACK_DEFERRAL = "input_bypass_playback_deferral"
        // The user asked for this INCREMENTAL sync, so it also looks for new artist images next
        // to songs that didn't change. FULL and REBUILD always do.
        const val INPUT_USER_REQUESTED = "input_user_requested"
        // Tags scans of the whole library the user asked for. An incremental sync that replaced
        // one would skip the files it had not read yet, so SyncManager lets them finish.
        const val TAG_WHOLE_LIBRARY =
            "com.pixel.player.data.worker.SyncWorker.WholeLibrary"
        // Tags requests that wait while music plays, so SyncManager can tell a sync sitting
        // in its playback-deferral backoff apart from other pending work.
        const val TAG_PLAYBACK_DEFERRABLE =
            "com.pixel.player.data.worker.SyncWorker.PlaybackDeferrable"
        // INCREMENTAL syncs back off this many times while playback is active
        // before running anyway. With WorkManager's exponential backoff
        // (30s -> 60s -> 2m -> 4m -> 8m -> ...), 5 retries cover ~16 minutes.
        internal const val MAX_PLAYBACK_DEFERRALS = 5
        // A REBUILD that keeps skipping unreadable songs is retried this many times
        // (30s -> 60s -> 2m backoff) before failing with the stored library kept.
        internal const val MAX_PARTIAL_REBUILD_RETRIES = 3
        // Consecutive partial non-REBUILD scans that may hold back the watermark and one-shot
        // rescan flags before advancing anyway to avoid endless full/deep rescans on a corrupt row.
        internal const val MAX_PARTIAL_SCAN_DEFERRALS = 3
        private const val SYNC_WORKER_STATE_PREFS = "sync_worker_state"
        private const val KEY_CONSECUTIVE_PARTIAL_SCANS = "consecutive_partial_scans"
        // Which scan was interrupted, and the last song it stored in SCAN_ORDER.
        private const val KEY_INTERRUPTED_SCAN = "interrupted_scan"
        private const val KEY_INTERRUPTED_SCAN_ALBUM = "interrupted_scan_album"
        private const val KEY_INTERRUPTED_SCAN_SONG = "interrupted_scan_song"
        private const val PROGRESS_BATCH_SIZE = 50
        private const val LONG_SCAN_SONG_COUNT = 1_000
        private const val NOTIFICATION_INTERVAL_MS = 1_000L
        /** See [UserPreferencesRepository.getMetadataCharsetRepairVersion]. */
        const val CURRENT_METADATA_CHARSET_REPAIR_VERSION = 2
        const val CURRENT_EMBEDDED_TAG_SCAN_VERSION = 1

        const val PROGRESS_CURRENT = "progress_current"
        const val PROGRESS_TOTAL = "progress_total"
        const val PROGRESS_PHASE = "progress_phase"
        const val OUTPUT_TOTAL_SONGS = "output_total_songs"

        private const val GENRE_CACHE_TTL_MS = 60 * 60 * 1000L
        @Volatile private var genreMapCache: Map<Long, String> = emptyMap()
        @Volatile private var genreMapCacheTimestamp: Long = 0L
        
        fun invalidateGenreCache() {
            genreMapCache = emptyMap()
            genreMapCacheTimestamp = 0L
            Timber.tag(TAG).d("Genre cache invalidated")
        }

        fun startUpSyncWork(deepScan: Boolean = false) =
                OneTimeWorkRequestBuilder<SyncWorker>()
                        .setInputData(
                                workDataOf(
                                        INPUT_FORCE_METADATA to deepScan,
                                        INPUT_RUN_MAINTENANCE to true,
                                        INPUT_SYNC_MODE to SyncMode.INCREMENTAL.name
                                )
                        )
                        .addTag(TAG_PLAYBACK_DEFERRABLE)
                        .build()

        fun incrementalSyncWork(
            runMaintenance: Boolean = true,
            bypassPlaybackDeferral: Boolean = false,
            userRequested: Boolean = false
        ) =
                OneTimeWorkRequestBuilder<SyncWorker>()
                        .setInputData(
                                workDataOf(
                                        INPUT_SYNC_MODE to SyncMode.INCREMENTAL.name,
                                        INPUT_RUN_MAINTENANCE to runMaintenance,
                                        INPUT_BYPASS_PLAYBACK_DEFERRAL to bypassPlaybackDeferral,
                                        INPUT_USER_REQUESTED to userRequested
                                )
                        )
                        .apply { if (!bypassPlaybackDeferral) addTag(TAG_PLAYBACK_DEFERRABLE) }
                        .build()

        fun fullSyncWork(
            deepScan: Boolean = false
        ) =
                OneTimeWorkRequestBuilder<SyncWorker>()
                        .setInputData(
                                workDataOf(
                                        INPUT_SYNC_MODE to SyncMode.FULL.name,
                                        INPUT_FORCE_METADATA to deepScan,
                                        INPUT_RUN_MAINTENANCE to true
                                )
                        )
                        .addTag(TAG_WHOLE_LIBRARY)
                        .build()

        fun rebuildDatabaseWork() =
                OneTimeWorkRequestBuilder<SyncWorker>()
                        .setInputData(
                                workDataOf(
                                        INPUT_SYNC_MODE to SyncMode.REBUILD.name,
                                        INPUT_RUN_MAINTENANCE to true
                                )
                        )
                        .addTag(TAG_WHOLE_LIBRARY)
                        .build()

        fun periodicMaintenanceWork(): PeriodicWorkRequest {
            val constraints = Constraints.Builder()
                .setRequiresCharging(true)
                .setRequiredNetworkType(NetworkType.UNMETERED)
                .setRequiresStorageNotLow(true)
                .build()
            return PeriodicWorkRequestBuilder<SyncWorker>(24, TimeUnit.HOURS)
                .setInputData(
                    workDataOf(
                        INPUT_SYNC_MODE to SyncMode.INCREMENTAL.name,
                        INPUT_RUN_MAINTENANCE to true
                    )
                )
                .setConstraints(constraints)
                .build()
        }
    }
    
}
