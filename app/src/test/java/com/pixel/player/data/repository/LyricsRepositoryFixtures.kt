package com.pixel.player.data.repository

import android.content.Context
import com.pixel.player.data.database.LyricsDao
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsLookupEntity
import com.pixel.player.data.database.SavedLyricsInfo
import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsResolution
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.Song
import com.pixel.player.data.network.lyrics.LrcLibApiService
import com.pixel.player.data.network.lyrics.LrcLibResponse
import com.pixel.player.data.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.flowOf

/** The lyrics tables in memory, with the DAO's own rules about what may replace what. */
internal class FakeLyricsDao : LyricsDao by mockk<LyricsDao>(relaxed = true) {
    val rows = ConcurrentHashMap<Long, LyricsEntity>()
    val lookups = ConcurrentHashMap<Long, LyricsLookupEntity>()

    /** What the library scan stored from the songs' tags. */
    val scannedTags = ConcurrentHashMap<Long, String>()

    override suspend fun insert(lyrics: LyricsEntity) {
        rows[lyrics.songId] = lyrics
    }

    override suspend fun insertAutomatic(lyrics: LyricsEntity): LyricsEntity? =
        super<LyricsDao>.insertAutomatic(lyrics)

    override suspend fun insertUserChoice(lyrics: LyricsEntity) = super<LyricsDao>.insertUserChoice(lyrics)

    override suspend fun rememberMiss(songId: Long, query: String, missedAt: Long) =
        super<LyricsDao>.rememberMiss(songId, query, missedAt)

    override suspend fun resetLyrics(songId: Long) = super<LyricsDao>.resetLyrics(songId)

    override suspend fun getLyrics(songId: Long): LyricsEntity? = rows[songId]

    override suspend fun deleteLyrics(songId: Long) {
        rows.remove(songId)
    }

    override suspend fun deleteAll() = rows.clear()

    override suspend fun getSavedLyricsInfo(songIds: List<Long>): List<SavedLyricsInfo> =
        songIds.mapNotNull { rows[it] }.map { SavedLyricsInfo(it.songId, it.source, it.fileModifiedAt) }

    override suspend fun getScannedTagLyrics(songId: Long): String? = scannedTags[songId]

    override suspend fun getLookup(songId: Long): LyricsLookupEntity? = lookups[songId]

    override suspend fun insertLookup(lookup: LyricsLookupEntity) {
        lookups[lookup.songId] = lookup
    }

    override suspend fun deleteLookup(songId: Long) {
        lookups.remove(songId)
    }

    override suspend fun deleteAllLookups() = lookups.clear()
}

/** LRCLIB answering every search with [answer] and knowing no exact matches. */
internal class FakeLrcLib(
    private val answer: suspend (Query) -> List<LrcLibResponse> = { emptyList() }
) : LrcLibApiService {
    data class Query(val text: String?, val title: String?, val artist: String?)

    val queries = CopyOnWriteArrayList<Query>()

    override suspend fun getLyrics(
        trackName: String,
        artistName: String,
        albumName: String,
        duration: Int
    ): LrcLibResponse? = null

    override suspend fun searchLyrics(
        query: String?,
        trackName: String?,
        artistName: String?,
        albumName: String?
    ): Array<LrcLibResponse>? {
        val asked = Query(query, trackName, artistName)
        queries += asked
        return answer(asked).toTypedArray()
    }
}

internal fun lyricsPreferences(
    externalLyricsEnabled: Boolean = true,
    sourcePreference: LyricsSourcePreference = LyricsSourcePreference.EMBEDDED_FIRST,
    syncOffsets: MutableMap<String, Int> = ConcurrentHashMap()
): UserPreferencesRepository = mockk {
    every { externalLyricsEnabledFlow } returns flowOf(externalLyricsEnabled)
    every { lyricsSourcePreferenceFlow } returns flowOf(sourcePreference)
    coEvery { getLyricsSyncOffset(any()) } answers { syncOffsets[firstArg<String>()] ?: 0 }
    coEvery { setLyricsSyncOffset(any(), any()) } answers {
        syncOffsets[firstArg<String>()] = secondArg<Int>()
    }
    coEvery { clearLyricsSyncOffsets() } answers { syncOffsets.clear() }
}

/** A repository whose songs carry [tagFields] and the composer tag [composers] in their files. */
internal fun lyricsRepository(
    dao: LyricsDao = FakeLyricsDao(),
    lrcLib: LrcLibApiService = FakeLrcLib(),
    preferences: UserPreferencesRepository = lyricsPreferences(),
    cloudSongLyrics: CloudSongLyricsSource = mockk(relaxed = true),
    isOnline: Boolean = true,
    tagFields: Map<String, Array<String>>? = null,
    composers: List<String> = emptyList()
): LyricsRepositoryImpl = LyricsRepositoryImpl(
    context = mockk<Context>(relaxed = true) {
        every { filesDir } returns File(System.getProperty("java.io.tmpdir"), "lyrics-repository-test")
    },
    lrcLibApiServiceProvider = dagger.Lazy { lrcLib },
    lyricsDao = dao,
    userPreferencesRepository = preferences,
    cloudSongLyrics = cloudSongLyrics
).apply {
    hasNetwork = { isOnline }
    lyricFieldsReader = { tagFields }
    composersReader = { composers }
}

internal suspend fun LyricsRepositoryImpl.lyricsFor(
    song: Song,
    sourcePreference: LyricsSourcePreference = LyricsSourcePreference.EMBEDDED_FIRST
): Lyrics? = (resolveLyrics(song, sourcePreference, EmbeddedLyricsFallbackPolicy.GO_ONLINE) as? LyricsResolution.Found)
    ?.lyrics

/** The text on screen, whichever way these lyrics are timed. */
internal fun Lyrics?.firstLine(): String? =
    this?.synced?.firstOrNull()?.line ?: this?.plain?.firstOrNull()

internal fun lyricsSong(
    id: String,
    title: String,
    artist: String,
    path: String = "",
    duration: Long = 180_000L
): Song =
    Song.emptySong().copy(id = id, title = title, artist = artist, album = "Album", path = path, duration = duration)

internal fun lrcLibRecord(
    name: String,
    artistName: String,
    duration: Double = 180.0,
    syncedLyrics: String? = "[00:01.00]First line\n[00:05.00]Second line",
    lyricsfile: String? = null
): LrcLibResponse = LrcLibResponse(
    id = "$name/$artistName/$syncedLyrics".hashCode(),
    name = name,
    artistName = artistName,
    albumName = "Album",
    duration = duration,
    plainLyrics = null,
    syncedLyrics = syncedLyrics,
    lyricsfile = lyricsfile
)
