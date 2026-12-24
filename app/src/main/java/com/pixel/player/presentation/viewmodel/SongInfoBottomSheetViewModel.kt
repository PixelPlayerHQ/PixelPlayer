package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeSongUri

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.media.RingtoneManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.R
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.toArtist
import com.pixel.player.data.media.AudioMetadataReader
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Song
import com.pixel.player.data.musicbrainz.MusicBrainzMatch
import com.pixel.player.data.musicbrainz.MusicBrainzRepository
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.offline.OfflineDownload
import com.pixel.player.data.preferences.MixPreferences
import com.pixel.player.utils.AudioMeta
import com.pixel.player.utils.AudioMetaUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

@HiltViewModel
class SongInfoBottomSheetViewModel @Inject constructor(
    private val musicDao: MusicDao,
    private val cloudOfflineRepository: CloudOfflineRepository,
    private val musicBrainzRepository: MusicBrainzRepository,
    private val mixPreferences: MixPreferences,
    @ApplicationContext private val appContext: Context,
    private val navidromeAccounts: dagger.Lazy<NavidromeAccounts>,
) : ViewModel() {

    data class SongLocationInfo(
        @StringRes val labelRes: Int,
        val value: String,
        val isCloud: Boolean,
    )

    enum class ToneTarget {
        Ringtone,
        Notification,
        Alarm,
    }

    sealed interface ToneActionResult {
        data class Success(val message: String) : ToneActionResult
        data class NeedsSystemWritePermission(val message: String) : ToneActionResult
        data class Error(val message: String) : ToneActionResult
    }

    sealed interface MusicBrainzUiState {
        data object Idle : MusicBrainzUiState
        data object Loading : MusicBrainzUiState
        data class Results(val matches: List<MusicBrainzMatch>) : MusicBrainzUiState
        data class Error(val message: String) : MusicBrainzUiState
        data object Applied : MusicBrainzUiState
    }

    private val _audioMeta = MutableStateFlow<AudioMeta?>(null)
    private val _resolvedArtists = MutableStateFlow<ImmutableList<Artist>>(persistentListOf())
    private val _offlineDownload = MutableStateFlow<OfflineDownload?>(null)
    private val _musicBrainzState = MutableStateFlow<MusicBrainzUiState>(MusicBrainzUiState.Idle)
    private var offlineObservationJob: Job? = null
    private var artistsJob: Job? = null
    private var audioMetaJob: Job? = null
    private var audioMetaSongId: String? = null
    val resolvedArtists: StateFlow<ImmutableList<Artist>> = _resolvedArtists.asStateFlow()

    val audioMeta: StateFlow<AudioMeta?> = _audioMeta.asStateFlow()
    val offlineDownload: StateFlow<OfflineDownload?> = _offlineDownload.asStateFlow()
    val musicBrainzState: StateFlow<MusicBrainzUiState> = _musicBrainzState.asStateFlow()
    val excludedSongIds: StateFlow<Set<String>> = mixPreferences.excludedSongIdsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun toggleSongMixExclusion(song: Song) {
        viewModelScope.launch {
            mixPreferences.toggleSongExcludedFromMix(song.id)
        }
    }

    fun bindSong(song: Song) {
        offlineObservationJob?.cancel()
        _offlineDownload.value = null
        _musicBrainzState.value = MusicBrainzUiState.Idle
        if (!CloudOfflineRepository.isCloudSong(song)) return
        offlineObservationJob = viewModelScope.launch {
            cloudOfflineRepository.observe(song).collect { download ->
                _offlineDownload.value = download
            }
        }
    }

    fun toggleOfflineDownload(song: Song) {
        if (!CloudOfflineRepository.isCloudSong(song)) return
        viewModelScope.launch {
            if (_offlineDownload.value != null) {
                cloudOfflineRepository.remove(song)
            } else {
                cloudOfflineRepository.enqueue(song)
            }
        }
    }

    fun retryOfflineDownload(song: Song) {
        viewModelScope.launch { cloudOfflineRepository.enqueue(song) }
    }

    fun searchMusicBrainz(song: Song) {
        if (_musicBrainzState.value is MusicBrainzUiState.Loading) return
        viewModelScope.launch {
            _musicBrainzState.value = MusicBrainzUiState.Loading
            _musicBrainzState.value = runCatching { musicBrainzRepository.search(song) }
                .fold(
                    onSuccess = { MusicBrainzUiState.Results(it) },
                    onFailure = {
                        MusicBrainzUiState.Error(
                            it.localizedMessage
                                ?: appContext.getString(R.string.musicbrainz_search_failed_fallback)
                        )
                    }
                )
        }
    }

    fun applyMusicBrainzMatch(song: Song, match: MusicBrainzMatch) {
        viewModelScope.launch {
            _musicBrainzState.value = MusicBrainzUiState.Loading
            _musicBrainzState.value = runCatching {
                musicBrainzRepository.apply(song, match)
            }.fold(
                onSuccess = { MusicBrainzUiState.Applied },
                onFailure = {
                    MusicBrainzUiState.Error(
                        it.localizedMessage
                            ?: appContext.getString(R.string.musicbrainz_save_failed_fallback)
                    )
                }
            )
        }
    }

    fun dismissMusicBrainz() {
        _musicBrainzState.value = MusicBrainzUiState.Idle
    }

    fun loadArtistsForSong(song: Song) {
        artistsJob?.cancel()
        val refs = song.artists
        if (refs.isEmpty() || refs.size < 2) {
            _resolvedArtists.value = persistentListOf()
            return
        }
        artistsJob = viewModelScope.launch {
            _resolvedArtists.value = withContext(Dispatchers.IO) {
                val ids = refs.map { it.id }.filter { it > 0L }.distinct()
                val entitiesById = if (ids.isNotEmpty()) {
                    musicDao.getArtistsByIds(ids).associateBy { it.id }
                } else {
                    emptyMap()
                }
                refs.map { ref ->
                    entitiesById[ref.id]?.toArtist()
                        ?: Artist(id = ref.id, name = ref.name, songCount = 0)
                }.toImmutableList()
            }
        }
    }

    suspend fun readSourceUrl(song: Song, offlineFilePath: String?): String? = withContext(Dispatchers.IO) {
        val isCloudSong = CloudOfflineRepository.isCloudSong(song)
        val path = if (isCloudSong) offlineFilePath else song.path
        path?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf(File::isFile)?.let { file ->
            return@withContext AudioMetadataReader.readSourceUrl(appContext, Uri.fromFile(file))
        }
        if (isCloudSong) return@withContext null
        val uri = song.contentUriString.toUri()
        if (uri.scheme == "content" || uri.scheme == "file") {
            AudioMetadataReader.readSourceUrl(appContext, uri)
        } else {
            null
        }
    }

    fun loadAudioMeta(song: Song) {
        audioMetaJob?.cancel()
        if (audioMetaSongId != song.id) {
            audioMetaSongId = song.id
            _audioMeta.value = null
        }
        // Assigned on the main thread, where a cancelled load never gets to: only the latest song's
        // values are shown.
        audioMetaJob = viewModelScope.launch {
            _audioMeta.value = withContext(Dispatchers.IO) {
                AudioMetaUtils.getAudioMetadata(
                    musicDao = musicDao,
                    id = song.id.toLongOrNull() ?: -1L,
                    filePath = song.path,
                    deepScan = false
                )
            }
        }
    }

    fun getSongLocationInfo(song: Song): SongLocationInfo {
        val provider = getCloudProviderLabel(song.contentUriString)
        return if (provider != null) {
            SongLocationInfo(
                labelRes = R.string.song_info_label_provider,
                value = navidromeSourceLabel(song.contentUriString)?.let { "$provider · $it" } ?: provider,
                isCloud = true,
            )
        } else {
            SongLocationInfo(
                labelRes = R.string.song_info_label_path,
                value = song.path,
                isCloud = false,
            )
        }
    }

    fun hasSystemWritePermission(): Boolean {
        return Settings.System.canWrite(appContext)
    }

    fun createSystemWriteSettingsIntent(): Intent {
        return Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = "package:${appContext.packageName}".toUri()
        }
    }

    fun setSongAsTone(song: Song, target: ToneTarget, onComplete: (ToneActionResult) -> Unit) {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                setSongAsToneInternal(song, target)
            }
            onComplete(result)
        }
    }

    fun isSongEditable(song: Song): Boolean {
        if (getCloudProviderLabel(song.contentUriString) != null) return false

        if (song.path.isNotBlank()) {
            val file = File(song.path)
            return file.exists() && file.isFile
        }

        val uri = song.contentUriString
        return uri.startsWith("content://") || uri.startsWith("file://")
    }

    /** "<account> on <server>" for a Navidrome / Subsonic song, so songs of several servers can be told apart. */
    private fun navidromeSourceLabel(contentUriString: String): String? {
        val ref = NavidromeSongUri.parse(contentUriString) ?: return null
        val accounts = navidromeAccounts.get()
        val summary = accounts.get(accounts.accountIdOf(ref))?.accountFlow?.value ?: return null
        return appContext.getString(R.string.navidrome_accounts_source_badge, summary.displayName, summary.serverHost)
    }

    private fun getCloudProviderLabel(contentUriString: String): String? {
        val normalized = contentUriString.lowercase().trim()
        return when {
            normalized.startsWith("navidrome://") || normalized.startsWith("navidrome:") -> "Navidrome"
            normalized.startsWith("jellyfin://") || normalized.startsWith("jellyfin:") -> "Jellyfin"
            else -> null
        }
    }

    private suspend fun setSongAsToneInternal(song: Song, target: ToneTarget): ToneActionResult {
        if (getCloudProviderLabel(song.contentUriString) != null) {
            return ToneActionResult.Error(
                appContext.getString(R.string.song_info_ringtone_local_only)
            )
        }

        val ringtoneUri = runCatching { resolveMediaStoreAudioUri(song) }.getOrNull()
            ?: return ToneActionResult.Error(
                appContext.getString(R.string.song_info_ringtone_missing_file)
            )

        if (!Settings.System.canWrite(appContext)) {
            return ToneActionResult.NeedsSystemWritePermission(
                appContext.getString(R.string.song_info_ringtone_permission_prompt)
            )
        }

        return runCatching {
            markAsToneCandidate(ringtoneUri, target)
            RingtoneManager.setActualDefaultRingtoneUri(
                appContext,
                target.ringtoneManagerType,
                ringtoneUri,
            )
            ToneActionResult.Success(
                appContext.getString(
                    R.string.song_info_tone_success,
                    song.title,
                    appContext.getString(target.successLabelResId),
                )
            )
        }.getOrElse { throwable ->
            ToneActionResult.Error(
                appContext.getString(
                    R.string.song_info_ringtone_failed,
                    throwable.localizedMessage ?: throwable.javaClass.simpleName
                )
            )
        }
    }

    private suspend fun resolveMediaStoreAudioUri(song: Song): Uri? {
        song.id.toLongOrNull()
            ?.takeIf { it > 0L }
            ?.let { id ->
                ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
            }
            ?.takeIf(::mediaStoreAudioExists)
            ?.let { return it }

        song.contentUriString
            .takeIf { it.startsWith("content://") }
            ?.toUri()
            ?.takeIf { it.authority == MediaStore.AUTHORITY }
            ?.let { return it }

        findMediaStoreAudioUriByPath(song.path)?.let { return it }

        val file = File(song.path)
        if (!file.exists()) return null

        return scanAudioFile(file, song.mimeType)
            ?.takeIf { it.authority == MediaStore.AUTHORITY }
            ?: findMediaStoreAudioUriByPath(song.path)
    }

    private fun findMediaStoreAudioUriByPath(path: String): Uri? {
        if (path.isBlank()) return null
        val projection = arrayOf(MediaStore.Audio.Media._ID)
        val selection = "${MediaStore.Audio.Media.DATA} = ?"
        val selectionArgs = arrayOf(path)

        return runCatching {
            appContext.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) {
                    null
                } else {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID))
                    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                }
            }
        }.getOrNull()
    }

    private suspend fun scanAudioFile(file: File, mimeType: String?): Uri? =
        suspendCancellableCoroutine { continuation ->
            val mimeTypes = mimeType
                ?.takeIf { it.isNotBlank() }
                ?.let { arrayOf(it) }
            MediaScannerConnection.scanFile(
                appContext,
                arrayOf(file.absolutePath),
                mimeTypes,
            ) { _, uri ->
                if (continuation.isActive) {
                    continuation.resume(uri)
                }
            }
        }

    private fun mediaStoreAudioExists(uri: Uri): Boolean {
        return runCatching {
            appContext.contentResolver.query(
                uri,
                arrayOf(MediaStore.Audio.Media._ID),
                null,
                null,
                null,
            )?.use { cursor ->
                cursor.moveToFirst()
            } == true
        }.getOrDefault(false)
    }

    private fun markAsToneCandidate(uri: Uri, target: ToneTarget) {
        runCatching {
            val values = ContentValues().apply {
                when (target) {
                    ToneTarget.Ringtone -> put(MediaStore.Audio.Media.IS_RINGTONE, true)
                    ToneTarget.Notification -> put(MediaStore.Audio.Media.IS_NOTIFICATION, true)
                    ToneTarget.Alarm -> put(MediaStore.Audio.Media.IS_ALARM, true)
                }
            }
            appContext.contentResolver.update(uri, values, null, null)
        }
    }

    private val ToneTarget.ringtoneManagerType: Int
        get() = when (this) {
            ToneTarget.Ringtone -> RingtoneManager.TYPE_RINGTONE
            ToneTarget.Notification -> RingtoneManager.TYPE_NOTIFICATION
            ToneTarget.Alarm -> RingtoneManager.TYPE_ALARM
        }

    private val ToneTarget.successLabelResId: Int
        get() = when (this) {
            ToneTarget.Ringtone -> R.string.song_info_tone_ringtone_label
            ToneTarget.Notification -> R.string.song_info_tone_notification_label
            ToneTarget.Alarm -> R.string.song_info_tone_alarm_label
        }
}
