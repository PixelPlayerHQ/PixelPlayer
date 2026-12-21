package com.lostf1sh.pixelplayeross.data.worker

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.os.Build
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
import com.lostf1sh.pixelplayeross.data.database.AlbumEntity
import com.lostf1sh.pixelplayeross.data.database.ArtistEntity
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.SongArtistCrossRef
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import com.lostf1sh.pixelplayeross.data.database.SourceType
import com.lostf1sh.pixelplayeross.data.database.serializeArtistRefs
import com.lostf1sh.pixelplayeross.data.diagnostics.AdvancedPerformanceDiagnostics
import com.lostf1sh.pixelplayeross.data.diagnostics.PerformanceMetrics
import com.lostf1sh.pixelplayeross.data.model.ArtistRef
import com.lostf1sh.pixelplayeross.data.media.AudioMetadataReader
import com.lostf1sh.pixelplayeross.data.media.normalizeArtistMetadataValues
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.preferences.LocalAlbumGroupingSettings
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.LyricsRepository
import com.lostf1sh.pixelplayeross.data.repository.ArtistImageRepository
import com.lostf1sh.pixelplayeross.data.service.PlaybackActivityTracker
import com.lostf1sh.pixelplayeross.utils.AlbumArtCacheManager
import com.lostf1sh.pixelplayeross.utils.AlbumArtUtils
import com.lostf1sh.pixelplayeross.utils.AudioMetaUtils.getAudioMetadata
import com.lostf1sh.pixelplayeross.utils.DirectoryRuleResolver
import com.lostf1sh.pixelplayeross.utils.LocalArtworkUri
import com.lostf1sh.pixelplayeross.utils.buildLocalAudioSelection
import com.lostf1sh.pixelplayeross.utils.normalizeMetadataTextOrEmpty
import com.lostf1sh.pixelplayeross.utils.splitArtistsByDelimiters
import com.lostf1sh.pixelplayeross.utils.traceAsyncSection
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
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
 * Embedded MusicBrainz tags win; otherwise IDs stored earlier (a previous scan or a manual
 * lookup) survive a rescan that did not read tags. The three IDs move together so a recording
 * is never paired with another match's release or artist.
 */
internal fun SongEntity.withMusicBrainzIdsFallback(stored: SongEntity): SongEntity =
    if (mbRecordingId != null) {
        this
    } else {
        copy(
            mbRecordingId = stored.mbRecordingId,
            mbReleaseId = stored.mbReleaseId,
            mbArtistId = stored.mbArtistId
        )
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

private fun isDefaultMetadata(value: String): Boolean {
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
        private val localLibraryChangeTracker: LocalLibraryChangeTracker
) : CoroutineWorker(appContext, workerParams) {

    private val contentResolver: ContentResolver = appContext.contentResolver
    private var minSongDurationMs: Int = 10000
    private var minTracksPerAlbum: Int = 1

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

                    val artistDelimiters = userPreferencesRepository.artistDelimitersFlow.first()
                    val artistWordDelimiters = userPreferencesRepository.artistWordDelimitersFlow.first()
                    val extractArtistsFromTitle = userPreferencesRepository.extractArtistsFromTitleFlow.first()
                    val groupByAlbumArtist =
                            userPreferencesRepository.groupByAlbumArtistFlow.first()
                    val albumGrouping = userPreferencesRepository.getLocalAlbumGroupingSettings()
                    val rescanRequired =
                            userPreferencesRepository.artistSettingsRescanRequiredFlow.first()
                    val directoryRulesVersion =
                        userPreferencesRepository.getDirectoryRulesVersion()
                    val lastAppliedDirectoryRulesVersion =
                        userPreferencesRepository.getLastAppliedDirectoryRulesVersion()
                    val directoryRulesChanged =
                        directoryRulesVersion != lastAppliedDirectoryRulesVersion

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
                    minTracksPerAlbum = userPreferencesRepository.minTracksPerAlbumFlow.first()

                    Timber.tag(TAG)
                        .d(
                            "Artist delimiters=$artistDelimiters, groupByAlbumArtist=$groupByAlbumArtist, " +
                                "rescanRequired=$rescanRequired, directoryRulesChanged=$directoryRulesChanged " +
                                "(current=$directoryRulesVersion, applied=$lastAppliedDirectoryRulesVersion), " +
                                "metadataCharsetRepairPending=$metadataCharsetRepairPending"
                        )

                    // Snapshot before the first MediaStore read: a change reported after this
                    // point may be missing from this run and gets a follow-up sync.
                    localLibraryChangeTracker.onLocalScanStarted()

                    var hasUnindexedSongs = false
                    if (syncMode != SyncMode.REBUILD) {
                        val localSongIds = musicDao.getAllMediaStoreSongIds().toHashSet()
                        val mediaStoreSnapshot = fetchMediaStoreIds(directoryResolver)
                        val mediaStoreIds = mediaStoreSnapshot.ids
                        hasUnindexedSongs = mediaStoreIds.any { it !in localSongIds }

                        // An incomplete ID snapshot cannot tell a deleted file from a
                        // row whose ID could not be read; deleting on it would remove
                        // stored songs (with favorites and lyrics) that still exist.
                        val deletedIds = if (mediaStoreSnapshot.complete) {
                            localSongIds - mediaStoreIds
                        } else {
                            Timber.tag(TAG).w(
                                "MediaStore ID snapshot incomplete; skipping deleted-song cleanup this run"
                            )
                            emptySet()
                        }

                        if (deletedIds.isNotEmpty()) {
                            Timber.tag(TAG)
                                .i("Found ${deletedIds.size} deleted songs. Removing from database...")
                            setProgress(
                                workDataOf(
                                    PROGRESS_CURRENT to 0,
                                    PROGRESS_TOTAL to deletedIds.size,
                                    PROGRESS_PHASE to SyncProgress.SyncPhase.SAVING_TO_DATABASE.ordinal
                                )
                            )
                            musicDao.deleteSongsAndRelatedData(deletedIds.toList())
                        } else {
                            Timber.tag(TAG).d("No deleted songs found.")
                        }
                    }

                    val isFreshInstall = musicDao.getSongCount().first() == 0
                    val syncPlan = buildSyncExecutionPlan(
                        requestedMode = syncMode,
                        requestedForceMetadata = requestedForceMetadata,
                        requestedRunMaintenance = requestedRunMaintenance,
                        rescanRequired = rescanRequired,
                        directoryRulesChanged = directoryRulesChanged,
                        isFreshInstall = isFreshInstall,
                        embeddedTagScanRequired = embeddedTagScanRequired,
                        albumGroupingChanged = albumGrouping.requiresReindex
                    )

                    // Newly visible files can retain timestamps older than the last sync.
                    // Reconcile missing IDs without forcing unchanged songs through metadata
                    // processing, so a partial album import can recover on the next scan.
                    // The charset repair also reads without a cutoff, but leaves forceProcessAll
                    // alone, so rows whose stored text already matches the newly normalized
                    // MediaStore text are skipped by the per-row comparison.
                    val fetchTimestamp = localFetchTimestampSeconds(
                        plan = syncPlan,
                        hasUnindexedSongs = hasUnindexedSongs,
                        metadataCharsetRepairPending = metadataCharsetRepairPending,
                        lastSyncTimestampMs = lastSyncTimestamp
                    )

                    if (hasUnindexedSongs && !syncPlan.forceProcessAll) {
                        Timber.tag(TAG).i("Recovering unindexed MediaStore songs without a timestamp cutoff.")
                    }
                    if (metadataCharsetRepairPending && !syncPlan.forceProcessAll) {
                        Timber.tag(TAG).i(
                            "Re-checking stored metadata text once without a timestamp cutoff (charset repair v$CURRENT_METADATA_CHARSET_REPAIR_VERSION)."
                        )
                    }

                    Timber.tag(TAG)
                        .i("Fetching music from MediaStore (plan=${syncPlan.localScanMode}, since=$fetchTimestamp seconds)...")

                    val progressBatchSize = 50

                    val scanFetch = fetchMusicFromMediaStore(
                        fetchTimestamp,
                        syncPlan.forceMetadata,
                        directoryResolver,
                        syncPlan.forceProcessAll,
                        syncPlan.resetExistingLocalData,
                        metadataCharsetRepairPending,
                        embeddedTagScanRequired,
                        albumGrouping.requiresReindex && !syncPlan.forceMetadata &&
                            !metadataCharsetRepairPending && !embeddedTagScanRequired,
                        progressBatchSize
                    ) { current, total, phaseOrdinal ->
                        setProgress(
                            workDataOf(
                                PROGRESS_CURRENT to current,
                                PROGRESS_TOTAL to total,
                                PROGRESS_PHASE to phaseOrdinal
                            )
                        )
                    }

                    val songsToInsert = scanFetch.songs
                    val partialScanPrefs = applicationContext.getSharedPreferences(
                        SYNC_WORKER_STATE_PREFS,
                        Context.MODE_PRIVATE
                    )
                    val consecutivePartialScans = if (scanFetch.skippedCount == 0) {
                        0
                    } else {
                        partialScanPrefs.getInt(KEY_CONSECUTIVE_PARTIAL_SCANS, 0) + 1
                    }
                    val advanceSyncWatermark = shouldAdvanceSyncWatermark(
                        skippedCount = scanFetch.skippedCount,
                        consecutivePartialScans = consecutivePartialScans
                    )
                    Timber.tag(TAG)
                        .i("Fetched ${songsToInsert.size} new/modified songs from MediaStore.")

                    if (!canCommitLocalScan(syncPlan.resetExistingLocalData, scanFetch.skippedCount)) {
                        // Committing a partial REBUILD would replace the library with
                        // only the songs that read cleanly. Keep the stored library and
                        // let WorkManager retry, then give up if the rows stay unreadable.
                        if (shouldRetryPartialRebuild(runAttemptCount)) {
                            Timber.tag(TAG).w(
                                "REBUILD scan skipped ${scanFetch.skippedCount} song(s); " +
                                    "keeping the stored library and retrying (attempt=$runAttemptCount)"
                            )
                            return@withContext Result.retry()
                        }
                        Timber.tag(TAG).e(
                            "REBUILD scan still skipped ${scanFetch.skippedCount} song(s) after " +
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
                            mapOf("error" to "partial_rebuild", "skipped" to scanFetch.skippedCount.toString())
                        }
                        return@withContext Result.failure()
                    }

                    val indexedSongs = if (songsToInsert.isNotEmpty()) {
                        val allExistingArtists =
                                if (syncMode == SyncMode.REBUILD) {
                                    emptyList()
                                } else {
                                    musicDao.getAllArtistsListRaw()
                                }
                        val allExistingAlbums =
                                if (syncMode == SyncMode.REBUILD ||
                                    (albumGrouping.requiresReindex && !albumGrouping.byTitle)
                                ) {
                                    emptyList()
                                } else {
                                    musicDao.getLocalAlbumsForSync()
                                }

                        val existingArtistMetadata =
                                allExistingArtists.associate { it.id to (it.imageUrl to it.customImageUri) }
                        
                        val existingArtistIdMap = allExistingArtists.associate { it.name to it.id }.toMutableMap()
                        val maxArtistId = (musicDao.getMaxArtistId() ?: 0L).coerceAtLeast(0L)

                        Timber.tag(TAG)
                            .i("Processing ${songsToInsert.size} songs for upsert.")

                        preProcessAndDeduplicateWithMultiArtist(
                            songs = songsToInsert,
                            artistDelimiters = artistDelimiters,
                            wordDelimiters = artistWordDelimiters,
                            extractFromTitle = extractArtistsFromTitle,
                            groupByAlbumArtist = groupByAlbumArtist,
                            groupAlbumsByTitle = albumGrouping.byTitle,
                            includeUnchangedAlbumTracks = !syncPlan.forceProcessAll,
                            existingArtistMetadata = existingArtistMetadata,
                            existingAlbums = allExistingAlbums,
                            existingArtistIdMap = existingArtistIdMap,
                            initialMaxArtistId = maxArtistId
                        )
                    } else null
                    if (indexedSongs != null || syncMode == SyncMode.REBUILD) {
                        setProgress(
                            workDataOf(
                                PROGRESS_CURRENT to 0,
                                PROGRESS_TOTAL to (indexedSongs?.songs?.size ?: 0),
                                PROGRESS_PHASE to SyncProgress.SyncPhase.SAVING_TO_DATABASE.ordinal
                            )
                        )
                    }
                    if (!persistLocalScan(indexedSongs, syncPlan.resetExistingLocalData, albumGrouping, markGroupingApplied = advanceSyncWatermark)) {
                        return@withContext Result.retry()
                    }

                    if (!advanceSyncWatermark) {
                        partialScanPrefs.edit()
                            .putInt(KEY_CONSECUTIVE_PARTIAL_SCANS, consecutivePartialScans)
                            .apply()
                        // Songs were skipped: keep the watermark and every one-shot
                        // rescan flag where they are so the next scan re-reads them
                        // instead of leaving their stored rows stale forever.
                        Timber.tag(TAG).w(
                            "Scan skipped ${scanFetch.skippedCount} song(s) " +
                                "(consecutive=$consecutivePartialScans/$MAX_PARTIAL_SCAN_DEFERRALS); " +
                                "not advancing the sync watermark"
                        )
                    } else {
                        partialScanPrefs.edit().putInt(KEY_CONSECUTIVE_PARTIAL_SCANS, 0).apply()
                        if (scanFetch.skippedCount > 0) {
                            Timber.tag(TAG).w(
                                "Scan skipped ${scanFetch.skippedCount} song(s) for " +
                                    "$consecutivePartialScans consecutive run(s); advancing watermark " +
                                    "and one-shot rescan flags to avoid an endless full-rescan loop"
                            )
                        }
                        if (shouldClearArtistSettingsRescan(rescanRequired, syncPlan.forceProcessAll, isFreshInstall)) {
                            userPreferencesRepository.clearArtistSettingsRescanRequired()
                        }

                        if (directoryRulesChanged) {
                            userPreferencesRepository.markDirectoryRulesVersionApplied(
                                directoryRulesVersion
                            )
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
                        songsToInsert.size.toLong()
                    )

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
                        artistImageRepository.clearCache()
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
                    artistImageRepository.clearCache()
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

    /** Data class to hold the result of multi-artist preprocessing. */
    private data class MultiArtistProcessResult(
        val songs: List<SongEntity>,
        val albums: List<AlbumEntity>,
        val artists: List<ArtistEntity>,
        val crossRefs: List<SongArtistCrossRef>
    )

    private suspend fun persistLocalScan(
        indexedSongs: MultiArtistProcessResult?,
        rebuild: Boolean,
        albumGrouping: LocalAlbumGroupingSettings,
        markGroupingApplied: Boolean = true
    ): Boolean = localScanCommitMutex.withLock {
        if (userPreferencesRepository.getLocalAlbumGroupingSettings().indexVersion != albumGrouping.indexVersion) {
            return@withLock false
        }
        if (rebuild) {
            musicDao.rebuildLocalMusicDataWithCrossRefs(
                songs = indexedSongs?.songs.orEmpty(),
                albums = indexedSongs?.albums.orEmpty(),
                artists = indexedSongs?.artists.orEmpty(),
                crossRefs = indexedSongs?.crossRefs.orEmpty()
            )
        } else if (indexedSongs != null) {
            val (songs, albums, artists, crossRefs) = indexedSongs
            musicDao.incrementalSyncMusicData(songs, albums, artists, crossRefs, deletedSongIds = emptyList())
        }
        if (albumGrouping.requiresReindex && markGroupingApplied) {
            userPreferencesRepository.markLocalAlbumGroupingApplied(albumGrouping.indexVersion)
        }
        true
    }

    /** Songs read cleanly, plus how many rows/files were skipped along the way. */
    private data class LocalScanFetch(
        val songs: List<ScannedSong>,
        val skippedCount: Int
    )

    /**
     * Artist tag values only need to live between file scanning and relationship generation.
     * Keeping them beside the entity avoids a database migration or a delimiter-dependent
     * encoding in [SongEntity.artistName].
     */
    private data class ScannedSong(
        val entity: SongEntity,
        val artistValues: List<String>,
        val readEmbeddedTags: Boolean,
        val previousAlbumId: Long? = null,
    )

    /**
     * Process songs with multi-artist support. Splits artist names by delimiters and creates proper
     * cross-references.
     */
    private suspend fun preProcessAndDeduplicateWithMultiArtist(
            songs: List<ScannedSong>,
            artistDelimiters: List<String>,
            wordDelimiters: List<String> = emptyList(),
            extractFromTitle: Boolean = true,
            groupByAlbumArtist: Boolean,
            groupAlbumsByTitle: Boolean,
            includeUnchangedAlbumTracks: Boolean,
            existingArtistMetadata: Map<Long, Pair<String?, String?>>,
            existingAlbums: List<AlbumEntity>,
            existingArtistIdMap: MutableMap<String, Long>,
            initialMaxArtistId: Long
    ): MultiArtistProcessResult {
        
        val nextArtistId = AtomicLong(initialMaxArtistId + 1)
        val artistNameToId = existingArtistIdMap
        
        val allCrossRefs = mutableListOf<SongArtistCrossRef>()
        val artistTrackCounts = mutableMapOf<Long, Int>()
        val touchedArtistIds = HashSet<Long>()
        val fallbackSources = if (groupAlbumsByTitle && songs.any { buildTitleOnlyAlbumKey(it.entity.albumName) == null }) {
            existingAlbums.filter { buildTitleOnlyAlbumKey(it.title) == null }.map { it.id }.chunked(500)
                .flatMap { musicDao.getLocalAlbumGroupingSources(it) }
        } else {
            emptyList()
        }
        val albumIndex = LocalAlbumIndex(existingAlbums, groupAlbumsByTitle, fallbackSources)
        val artistSplitCache = mutableMapOf<String, List<String>>()
        val correctedSongs = ArrayList<SongEntity>(songs.size)

        songs.forEach { scannedSong ->
            val song = scannedSong.entity
            val rawArtistName = song.artistName
            val songArtistNameTrimmed = rawArtistName.trim()

            val allArtistsForSong =
                    artistSplitCache.getOrPut(
                        "${scannedSong.artistValues.joinToString("\u0001")}\u0000${song.title}\u0000$extractFromTitle"
                    ) {
                        collectArtistNames(
                            rawArtistNames = scannedSong.artistValues.ifEmpty { listOf(rawArtistName) },
                            title = song.title,
                            artistDelimiters = artistDelimiters,
                            wordDelimiters = wordDelimiters,
                            extractFromTitle = extractFromTitle
                        )
                    }

            allArtistsForSong.forEach { artistName ->
                val normalizedName = artistName.trim()
                if (normalizedName.isNotEmpty() && !artistNameToId.containsKey(normalizedName)) {
                     val id = nextArtistId.getAndIncrement()
                     artistNameToId[normalizedName] = id
                }
            }

            val primaryArtistName =
                    allArtistsForSong.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                            ?: songArtistNameTrimmed
            val primaryArtistId = artistNameToId[primaryArtistName] ?: song.artistId

            val effectiveAlbumArtistName =
                    primaryAlbumArtistName(song.albumArtist, artistDelimiters, wordDelimiters)
                            ?.let { name ->
                                // Reuse a track artist's spelling so both land on one artist row.
                                allArtistsForSong.firstOrNull { it.equals(name, ignoreCase = true) } ?: name
                            }
                            ?: primaryArtistName
            if (effectiveAlbumArtistName.isNotEmpty() && !artistNameToId.containsKey(effectiveAlbumArtistName)) {
                artistNameToId[effectiveAlbumArtistName] = nextArtistId.getAndIncrement()
            }
            val albumArtistId = artistNameToId[effectiveAlbumArtistName] ?: primaryArtistId
            touchedArtistIds.add(primaryArtistId)
            touchedArtistIds.add(albumArtistId)

            allArtistsForSong.forEachIndexed { index, artistName ->
                val normalizedName = artistName.trim()
                val artistId = artistNameToId[normalizedName]
                if (artistId != null) {
                    val isPrimary = (index == 0)
                    touchedArtistIds.add(artistId)
                    allCrossRefs.add(
                            SongArtistCrossRef(
                                    songId = song.id,
                                    artistId = artistId,
                                    isPrimary = isPrimary
                            )
                    )
                    artistTrackCounts[artistId] = (artistTrackCounts[artistId] ?: 0) + 1
                }
            }

            val finalAlbumId = albumIndex.idFor(song)

            val artistRefsForJson = allArtistsForSong.mapIndexed { index, name ->
                val normalizedName = name.trim()
                val artistId = artistNameToId[normalizedName] ?: 0L
                ArtistRef(id = artistId, name = normalizedName, isPrimary = index == 0)
            }.filter { it.name.isNotEmpty() }

            correctedSongs.add(
                    song.copy(
                            artistId = primaryArtistId,
                            artistName = rawArtistName,
                            albumArtistId = albumArtistId,
                            albumId = finalAlbumId,
                            artistsJson = serializeArtistRefs(artistRefsForJson)
                    )
            )
        }

        val storedAlbumTracks = if (includeUnchangedAlbumTracks) {
            val affectedAlbumIds = songs.mapNotNullTo(correctedSongs.mapTo(hashSetOf(), SongEntity::albumId)) {
                it.previousAlbumId
            }
            affectedAlbumIds.chunked(500).flatMap { albumIds ->
                musicDao.getLocalSongsByAlbumIdsForSync(albumIds)
            }
        } else {
            emptyList()
        }
        val songsByAlbum = mergeAlbumTracks(updated = correctedSongs, stored = storedAlbumTracks)
            .groupBy(SongEntity::albumId)
        val albumEntities = songsByAlbum.map { (catAlbumId, members) ->
             val songsInAlbum = if (groupAlbumsByTitle) members.sortedBy(SongEntity::id) else members
             val firstSong = songsInAlbum.first()
             val representativeAlbumArt = songsInAlbum.firstNotNullOfOrNull { it.albumArtUriString }
             val determinedAlbumArtist = chooseAlbumDisplayArtist(
                 songs = songsInAlbum,
                 preferAlbumArtist = groupByAlbumArtist
             )
             val determinedAlbumArtistId = resolveAlbumDisplayArtistId(
                 displayArtist = determinedAlbumArtist,
                 songs = songsInAlbum,
                 artistNameToId = artistNameToId,
                 artistDelimiters = artistDelimiters,
                 wordDelimiters = wordDelimiters
             )
             touchedArtistIds.add(determinedAlbumArtistId)
             val metadataAlbumArtist = songsInAlbum
                 .mapNotNull { song ->
                     song.albumArtist?.takeIf { it.isNotBlank() }
                 }
                 .groupingBy { it }
                 .eachCount()
                 .maxByOrNull { it.value }
                 ?.key

             AlbumEntity(
                 id = catAlbumId,
                 title = firstSong.albumName,
                 artistName = determinedAlbumArtist,
                 artistId = determinedAlbumArtistId,
                 albumArtUriString = representativeAlbumArt,
                 songCount = songsInAlbum.size,
                 dateAdded = firstSong.dateAdded,
                 year = firstSong.year,
                 albumArtist = metadataAlbumArtist
             )
        }

        val artistEntities = artistNameToId.mapNotNull { (name, id) ->
            if (id !in touchedArtistIds && id <= initialMaxArtistId) return@mapNotNull null
            val count = artistTrackCounts[id] ?: 0
            val metadata = existingArtistMetadata[id]
            ArtistEntity(
                id = id,
                name = name,
                trackCount = count,
                imageUrl = metadata?.first,
                customImageUri = metadata?.second
            )
        }

        return MultiArtistProcessResult(
                songs = correctedSongs,
                albums = albumEntities,
                artists = artistEntities,
                crossRefs = allCrossRefs
        )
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

    /** Raw data extracted from cursor - lightweight class for fast iteration */
    private data class RawSongData(
            val id: Long,
            val albumId: Long,
            val artistId: Long,
            val filePath: String,
            val mimeType: String?,
            val title: String,
            val artist: String,
            val album: String,
            val albumArtist: String?,
            val duration: Long,
            val trackNumber: Int,
            val discNumber: Int?,
            val year: Int,
            val dateAdded: Long,
            val dateModified: Long,
            val genre: String?
    )

    private fun isSongUnchanged(
        raw: RawSongData,
        existing: SongEntity?,
        metadataCharsetRepairPending: Boolean
    ): Boolean {
        if (existing == null) return false
        // The stored album artist can come from embedded tags, so it isn't compared below. During
        // the one-time charset repair, a replacement character in it still marks the row as damaged.
        if (metadataCharsetRepairPending && existing.albumArtist?.contains('\uFFFD') == true) {
            return false
        }

        val lastSlash = raw.filePath.lastIndexOf('/')
        val parentDir = if (lastSlash > 0) raw.filePath.substring(0, lastSlash) else ""
        val existingDateModifiedSeconds = existing.mediaStoreDateModified.takeIf { it > 0 }
            ?: TimeUnit.MILLISECONDS.toSeconds(existing.dateAdded)
        val existingDateAddedSeconds = existing.mediaStoreDateAdded.takeIf { it > 0 }
            ?: existingDateModifiedSeconds

        return existing.filePath == raw.filePath &&
            existing.parentDirectoryPath == parentDir &&
            (existing.titleUserEdited || existing.title == raw.title) &&
            (existing.artistUserEdited || existing.artistName == raw.artist) &&
            (existing.albumUserEdited || existing.albumName == raw.album) &&
            (existing.albumUserEdited || existing.albumId == raw.albumId) &&
            (existing.artistUserEdited || existing.artistId == raw.artistId) &&
            existing.duration == raw.duration &&
            existing.trackNumber == raw.trackNumber &&
            existing.discNumber == raw.discNumber &&
            existing.year == raw.year &&
            existingDateAddedSeconds == raw.dateAdded &&
            existingDateModifiedSeconds == raw.dateModified
    }

    private suspend fun fetchMusicFromMediaStore(
            sinceTimestamp: Long,
            forceMetadata: Boolean,
            directoryResolver: DirectoryRuleResolver,
            forceProcessAll: Boolean,
            resetExistingLocalData: Boolean,
            metadataCharsetRepairPending: Boolean,
            embeddedTagScanRequired: Boolean,
            keepUnchangedAlbumTags: Boolean,
            progressBatchSize: Int,
            onProgress: suspend (current: Int, total: Int, phaseOrdinal: Int) -> Unit
    ): LocalScanFetch = traceAsyncSection("SyncWorker.fetchMusicFromMediaStore") {
        val deepScan = forceMetadata
        val genreMap = fetchGenreMap()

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
                    val totalCount = cursor.count
                    onProgress(0, totalCount, SyncProgress.SyncPhase.FETCHING_MEDIASTORE.ordinal)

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
                            if (lastSlash > 0) {
                                val normalizedParent = data.substring(0, lastSlash)
                                if (directoryResolver.isBlocked(normalizedParent)) {
                                    continue
                                }
                            }

                            rawDataList.add(
                                RawSongData(
                                        id = cursor.getLong(idCol),
                                        albumId = cursor.getLong(albumIdCol),
                                        artistId = cursor.getLong(artistIdCol),
                                        filePath = data,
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

        if (rawDataList.isEmpty()) {
            Timber.tag(TAG).i("MediaStore cursor produced 0 raw songs after directory filtering")
            return@traceAsyncSection LocalScanFetch(emptyList(), skippedRowCount)
        }

        val rawSongCount = rawDataList.size
        val songsToProcess = if (forceProcessAll) {
              rawDataList.toList()
        } else {
            val results = mutableListOf<RawSongData>()
            
            rawDataList.chunked(500).forEach { batch ->
                val ids = batch.map { it.id }
                val existingMap = musicDao.getSongsByIdsListSimple(ids).associateBy { it.id }
                
                batch.forEach { raw ->
                    val existing = existingMap[raw.id]
                    if (!isSongUnchanged(raw, existing, metadataCharsetRepairPending)) {
                        results.add(raw)
                    }
                }
            }
            results
        }

        rawDataList.clear()

        val totalCount = songsToProcess.size
        Timber.tag(TAG).i(
            "MediaStore raw=$rawSongCount, songsToProcess=$totalCount, forceProcessAll=$forceProcessAll, resetExistingLocalData=$resetExistingLocalData"
        )
        if (totalCount == 0) {
            return@traceAsyncSection LocalScanFetch(emptyList(), skippedRowCount)
        }

        onProgress(0, totalCount, SyncProgress.SyncPhase.PROCESSING_FILES.ordinal)
        val processedCount = AtomicInteger(0)

        suspend fun reportProcessed() {
            val count = processedCount.incrementAndGet()
            if (count % progressBatchSize == 0 || count == totalCount) {
                onProgress(count, totalCount, SyncProgress.SyncPhase.PROCESSING_FILES.ordinal)
            }
        }

        val songs = mutableListOf<ScannedSong>()
        val skippedSongCount = AtomicInteger(0)
        for (batch in songsToProcess.chunked(200)) {
            val ids = batch.map { it.id }
            val existingMap = if (resetExistingLocalData) emptyMap() else musicDao.getSongsByIdsForSync(ids).associateBy { it.id }
            // A single file that throws while processing (unreadable, corrupt metadata,
            // artwork cache error) is skipped and logged; the rest of the library still
            // syncs instead of the whole run ending in Result.failure().
            val batchResults = mapConcurrentlySkippingFailures(
                items = batch,
                concurrencyLimit = 4,
                onFailure = { raw, e ->
                    skippedSongCount.incrementAndGet()
                    Timber.tag(TAG).w(
                        e,
                        "Skipping song that failed to process: id=${raw.id} path=${raw.filePath}"
                    )
                    reportProcessed()
                }
            ) { raw ->
                val localSong = existingMap[raw.id]
                val scannedMediaStoreSong =
                    processSongData(
                        raw = raw,
                        genreMap = genreMap,
                        deepScan = deepScan,
                        forceEmbeddedTagRead = embeddedTagScanRequired,
                        forceAlbumArtRefresh = deepScan ||
                            (localSong != null &&
                                (localSong.mediaStoreDateModified != raw.dateModified ||
                                    localSong.filePath != raw.filePath))
                    )

                val song = if (localSong != null) {
                    val keepAlbumTags = keepUnchangedAlbumTags &&
                        !scannedMediaStoreSong.readEmbeddedTags && raw.dateModified > 0 &&
                        localSong.mediaStoreDateModified == raw.dateModified &&
                        localSong.filePath == raw.filePath
                    scannedMediaStoreSong.entity.copy(
                        dateAdded = if (
                            localSong.mediaStoreDateAdded > 0 &&
                            localSong.mediaStoreDateAdded == scannedMediaStoreSong.entity.mediaStoreDateAdded
                        ) {
                            localSong.dateAdded
                        } else {
                            scannedMediaStoreSong.entity.dateAdded
                        },
                        lyrics = if (scannedMediaStoreSong.readEmbeddedTags) {
                            scannedMediaStoreSong.entity.lyrics
                        } else {
                            localSong.lyrics
                        },
                        title = if (localSong.titleUserEdited) localSong.title else scannedMediaStoreSong.entity.title,
                        artistName = if (localSong.artistUserEdited) localSong.artistName else scannedMediaStoreSong.entity.artistName,
                        albumName = if (localSong.albumUserEdited || keepAlbumTags) localSong.albumName else scannedMediaStoreSong.entity.albumName,
                        albumArtist = if (keepAlbumTags) localSong.albumArtist else scannedMediaStoreSong.entity.albumArtist,
                        genre = if (localSong.genreUserEdited) localSong.genre else scannedMediaStoreSong.entity.genre,
                        isFavorite = localSong.isFavorite,
                        trackNumber = if (localSong.trackNumber != 0) localSong.trackNumber else scannedMediaStoreSong.entity.trackNumber,
                        discNumber = localSong.discNumber ?: scannedMediaStoreSong.entity.discNumber,
                        albumArtUriString = scannedMediaStoreSong.entity.albumArtUriString,
                        titleUserEdited = localSong.titleUserEdited,
                        artistUserEdited = localSong.artistUserEdited,
                        albumUserEdited = localSong.albumUserEdited,
                        genreUserEdited = localSong.genreUserEdited
                    ).withMusicBrainzIdsFallback(localSong)
                } else {
                    scannedMediaStoreSong.entity
                }

                val artistValues = if (localSong?.artistUserEdited == true) {
                    listOf(localSong.artistName)
                } else {
                    scannedMediaStoreSong.artistValues
                }

                reportProcessed()
                scannedMediaStoreSong.copy(
                    entity = song,
                    artistValues = artistValues,
                    previousAlbumId = localSong?.albumId,
                )
            }
            songs.addAll(batchResults)
        }

        LocalScanFetch(songs, skippedRowCount + skippedSongCount.get())
    }

    /**
     * Process a single song's raw data into a SongEntity. This is the CPU/IO intensive work that
     * benefits from parallelization.
     */
    private suspend fun processSongData(
            raw: RawSongData,
            genreMap: Map<Long, String>,
            deepScan: Boolean,
            forceEmbeddedTagRead: Boolean,
            forceAlbumArtRefresh: Boolean
    ): ScannedSong {
        val lastSlash = raw.filePath.lastIndexOf('/')
        val parentDir = when {
            lastSlash > 0 -> raw.filePath.substring(0, lastSlash)
            lastSlash == 0 -> "/"
            else -> ""
        }
        val contentUriString =
                ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, raw.id)
                        .toString()

        // Scan-time artwork resolution is intentionally lightweight: it never extracts
        // embedded art (that can allocate a multi-MB ByteArray per song). The stable lazy
        // URI is stored and the image-loading path extracts/caches artwork on demand.
        // Artwork/audio-metadata enrichment is best-effort per file: a failure here keeps
        // the song with its MediaStore values instead of dropping it (or the whole sync).
        val albumArtUriString = try {
            AlbumArtUtils.getAlbumArtUriForLibraryScan(
                applicationContext,
                raw.id,
                forceAlbumArtRefresh
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Failed to resolve album art for ${raw.filePath}")
            null
        }
        val audioMetadata = if (deepScan) {
            try {
                getAudioMetadata(musicDao, raw.id, raw.filePath, true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Failed to read audio metadata for ${raw.filePath}")
                null
            }
        } else {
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
        var mbRecordingId: String? = null
        var mbReleaseId: String? = null
        var mbArtistId: String? = null

        val shouldAugmentMetadata = shouldReadEmbeddedMetadata(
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

        return ScannedSong(
            entity = SongEntity(
                id = raw.id,
                title = title,
                artistName = artist,
                artistId = raw.artistId,
                albumArtist = albumArtist,
                albumName = album,
                albumId = raw.albumId,
                contentUriString = contentUriString,
                albumArtUriString = albumArtUriString,
                duration = raw.duration,
                genre = genre,
                lyrics = embeddedLyrics,
                filePath = raw.filePath,
                parentDirectoryPath = parentDir,
                trackNumber = trackNumber,
                discNumber = discNumber,
                year = year,
                dateAdded =
                        raw.dateAdded.let { seconds ->
                            if (seconds > 0) TimeUnit.SECONDS.toMillis(seconds)
                            else System.currentTimeMillis()
                        },
                mimeType = audioMetadata?.mimeType ?: raw.mimeType,
                sampleRate = audioMetadata?.sampleRate,
                bitrate = audioMetadata?.bitrate,
                sourceType = SourceType.LOCAL,
                mediaStoreDateAdded = raw.dateAdded,
                mediaStoreDateModified = raw.dateModified,
                mbRecordingId = mbRecordingId,
                mbReleaseId = mbReleaseId,
                mbArtistId = mbArtistId
            ),
            artistValues = artistValues,
            readEmbeddedTags = readEmbeddedTags
        )
    }

    /** IDs read from MediaStore, and whether every row's ID could be read. */
    private data class MediaStoreIdSnapshot(val ids: Set<Long>, val complete: Boolean)

    /**
     * Fetches all IDs currently available in MediaStore to identify deleted songs.
     * [MediaStoreIdSnapshot.complete] is false when a row's ID could not be read: that
     * snapshot must not be used to decide which stored songs were deleted.
     */
    private fun fetchMediaStoreIds(directoryResolver: DirectoryRuleResolver): MediaStoreIdSnapshot {
        val ids = mutableSetOf<Long>()
        var complete = true
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA)
        val (selection, selectionArgs) = buildLocalAudioSelection(minSongDurationMs)

        contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            while (cursor.moveToNext()) {
                val id = try {
                    cursor.getLong(idCol)
                } catch (e: Exception) {
                    complete = false
                    Timber.tag(TAG).w(e, "Skipping MediaStore audio row with unreadable id")
                    continue
                }
                // If only the path is unreadable, keep the id: dropping it here would make
                // the caller delete the stored song as if the file had disappeared.
                val data = try {
                    cursor.getString(dataCol)
                } catch (e: Exception) {
                    Timber.tag(TAG).w(e, "Keeping MediaStore id $id with unreadable path")
                    null
                }
                if (data != null) {
                    val lastSlash = data.lastIndexOf('/')
                    val parentPath = when {
                        lastSlash > 0 && data.startsWith('/') -> data.substring(0, lastSlash)
                        lastSlash >= 0 -> File(data).parent?.let { File(it).absolutePath }
                        else -> null
                    }
                    if (parentPath != null && directoryResolver.isBlocked(parentPath)) {
                        continue
                    }
                }
                ids.add(id)
            }
        } ?: error("Unable to query MediaStore audio IDs")
        return MediaStoreIdSnapshot(ids, complete)
    }

    companion object {
        const val WORK_NAME = "com.lostf1sh.pixelplayeross.data.worker.SyncWorker"
        const val PERIODIC_MAINTENANCE_WORK_NAME =
            "com.lostf1sh.pixelplayeross.data.worker.SyncWorker.PeriodicMaintenance"
        private const val TAG = "SyncWorker"
        private val localScanCommitMutex = Mutex()
        const val INPUT_FORCE_METADATA = "input_force_metadata"
        const val INPUT_RUN_MAINTENANCE = "input_run_maintenance"
        const val INPUT_SYNC_MODE = "input_sync_mode"
        // When true, an INCREMENTAL sync ignores the "defer while playback active"
        // gate. Set for user-facing local delta scans so a just-downloaded song
        // still lands in the library immediately while the user is listening.
        const val INPUT_BYPASS_PLAYBACK_DEFERRAL = "input_bypass_playback_deferral"
        // Tags requests that wait while music plays, so SyncManager can tell a sync sitting
        // in its playback-deferral backoff apart from other pending work.
        const val TAG_PLAYBACK_DEFERRABLE =
            "com.lostf1sh.pixelplayeross.data.worker.SyncWorker.PlaybackDeferrable"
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
        /** See [UserPreferencesRepository.getMetadataCharsetRepairVersion]. */
        const val CURRENT_METADATA_CHARSET_REPAIR_VERSION = 1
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
            bypassPlaybackDeferral: Boolean = false
        ) =
                OneTimeWorkRequestBuilder<SyncWorker>()
                        .setInputData(
                                workDataOf(
                                        INPUT_SYNC_MODE to SyncMode.INCREMENTAL.name,
                                        INPUT_RUN_MAINTENANCE to runMaintenance,
                                        INPUT_BYPASS_PLAYBACK_DEFERRAL to bypassPlaybackDeferral
                                )
                        )
                        .apply { if (!bypassPlaybackDeferral) addTag(TAG_PLAYBACK_DEFERRABLE) }
                        .build()

        private val heavySyncConstraints: Constraints =
                Constraints.Builder()
                        .setRequiresStorageNotLow(true)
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
                        .setConstraints(heavySyncConstraints)
                        .build()

        fun rebuildDatabaseWork() =
                OneTimeWorkRequestBuilder<SyncWorker>()
                        .setInputData(
                                workDataOf(
                                        INPUT_SYNC_MODE to SyncMode.REBUILD.name,
                                        INPUT_RUN_MAINTENANCE to true
                                )
                        )
                        .setConstraints(heavySyncConstraints)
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
