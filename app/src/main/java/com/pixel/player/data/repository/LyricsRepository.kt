package com.pixel.player.data.repository

import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsResolution
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.OfflineLyrics
import com.pixel.player.data.model.Song

interface LyricsRepository {
    /**
     * The lyrics to show for [song]. Lyrics the user picked, imported or edited always win; the
     * other sources are tried in the order of [sourcePreference]. What was found online or on a
     * media server is saved and used when that source has its turn again.
     *
     * When the song's embedded lyrics are present and unreadable and an online search would come
     * next, [embeddedFallback] decides: go online, stay offline, or return
     * [LyricsResolution.EmbeddedUnusable] without any request so the user can be asked.
     */
    suspend fun resolveLyrics(
        song: Song,
        sourcePreference: LyricsSourcePreference,
        embeddedFallback: EmbeddedLyricsFallbackPolicy
    ): LyricsResolution

    /** The lyrics [song] has without a request, from the sources ranked above an online search. */
    suspend fun findOfflineLyrics(song: Song, sourcePreference: LyricsSourcePreference): OfflineLyrics

    /** The lyrics [song] shows now under the user's source priority, as far as no request is needed. */
    suspend fun currentLyrics(song: Song): Lyrics?

    /**
     * Fetch the best match from the remote API and save it as the user's choice, in place of the
     * [replaced] lyrics the song showed.
     */
    suspend fun fetchFromRemote(song: Song, replaced: Lyrics?): Result<Pair<Lyrics, String>>

    /**
     * Search for lyrics on remote API and return multiple results. When there are none under the
     * song's artist, its composers are tried one after another.
     */
    suspend fun searchRemote(song: Song): Result<Pair<String, List<LyricsSearchResult>>>

    /**
     * The composers to look for instead of [song]'s artist, read from its file. Empty when the
     * song is only streamed, or its tag names nobody but the artist.
     */
    suspend fun composersOf(song: Song): List<String>

    /**
     * Search for lyrics on remote API using query title and artist, and return multiple results.
     */
    suspend fun searchRemoteByQuery(title: String, artist: String? = null): Result<Pair<String, List<LyricsSearchResult>>>

    /**
     * Saves lyrics the user imported or edited. The song's sync offset stays only when they have
     * the same times as the [replaced] lyrics the song showed.
     */
    suspend fun updateLyrics(songId: String, lyricsContent: String, replaced: Lyrics?)

    /** Like [updateLyrics], for lyrics the user picked from an online search. */
    suspend fun savePickedLyrics(songId: String, lyricsContent: String, replaced: Lyrics?)

    /**
     * Forgets a song's saved lyrics and sync offset. Lyrics that came from an online search are
     * not brought back by an automatic one.
     */
    suspend fun resetLyrics(songId: String)

    /** Forgets all saved lyrics, sync offsets and what automatic searches remembered. */
    suspend fun resetAllLyrics()

    /**
     * Saves the lyrics files next to [songs] where they outrank what is saved, and reads changed
     * files again. Lyrics the user chose stay.
     *
     * @param songs List of songs to scan for, carrying the lyrics of their own tag
     * @param onProgress Callback for progress updates (current, total)
     * @return Number of songs updated
     */
    suspend fun scanAndAssignLocalLrcFiles(
        songs: List<Song>,
        onProgress: suspend (current: Int, total: Int) -> Unit
    ): Int
}
