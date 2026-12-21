package com.lostf1sh.pixelplayeross.data.repository

import com.lostf1sh.pixelplayeross.data.jellyfin.JellyfinRepository
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccounts
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeSongRef
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeSongUri
import com.lostf1sh.pixelplayeross.data.network.jellyfin.JellyfinApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicLyricsSource
import com.lostf1sh.pixelplayeross.data.network.navidrome.preferredLyrics
import com.lostf1sh.pixelplayeross.data.offline.CloudOfflineRepository
import dagger.Lazy
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * Where the "embedded" lyrics of a streamed Navidrome/Subsonic or Jellyfin song come from: the
 * tags of its finished download, else the lyrics its server reads from the file's tags and
 * sidecar files.
 *
 * A Navidrome song asks the server of its own account. The repositories are resolved lazily, which
 * keeps their credential restore off the thread that first injects the lyrics repository.
 */
@Singleton
class CloudSongLyricsSource @Inject constructor(
    private val offlineRepository: CloudOfflineRepository,
    private val navidromeAccounts: Lazy<NavidromeAccounts>,
    private val jellyfinRepository: Lazy<JellyfinRepository>,
    private val jellyfinApi: JellyfinApiService
) {
    /** The finished download of the streamed [song], or null when it has none. */
    suspend fun offlineCopy(song: Song): File? =
        offlineRepository.resolveLocalUri(song.contentUriString)?.path?.let(::File)

    /**
     * The server's lyrics for the streamed [song], or null when the server has none, its account
     * is signed out, or the request failed.
     */
    suspend fun serverLyrics(song: Song): Lyrics? {
        val navidromeId = song.navidromeId
        val jellyfinId = song.jellyfinId
        val result = when {
            navidromeId != null -> subsonicLyrics(navidromeId, song)
            jellyfinId != null -> jellyfinLyrics(jellyfinId)
            else -> return null
        }
        return result
            .onFailure { Timber.tag(TAG).w("Server lyrics unavailable: %s", it.message) }
            .getOrNull()
    }

    private suspend fun subsonicLyrics(songId: String, song: Song): Result<Lyrics?> {
        val ref = NavidromeSongUri.parse(song.contentUriString) ?: NavidromeSongRef(null, songId)
        val navidromeApi = navidromeAccounts.get().forSong(ref)?.api ?: return Result.success(null)
        val legacyQuery = legacyLyricsQuery(
            capabilities = navidromeApi.serverCapabilities().getOrNull(),
            structuredEndpointMissing = navidromeApi.isEndpointMissing(GET_LYRICS_BY_SONG_ID),
            song = song
        )
        return navidromeApi.getSongLyrics(songId, legacyQuery?.artist, legacyQuery?.title)
            .map { entries -> entries.preferredLyrics()?.toAppLyrics() }
    }

    private suspend fun jellyfinLyrics(itemId: String): Result<Lyrics?> {
        if (!jellyfinRepository.get().isLoggedIn) return Result.success(null)
        return jellyfinApi.getLyrics(itemId).map { it?.toAppLyrics() }
    }

    internal data class LegacyLyricsQuery(val artist: String, val title: String)

    internal companion object {
        private const val TAG = "CloudSongLyrics"
        private const val GET_LYRICS_BY_SONG_ID = "getLyricsBySongId"

        /**
         * Artist and title for the legacy `getLyrics` fallback, or null to skip it.
         *
         * Navidrome's `getLyrics` only matches the raw tag title, but the titles it reports carry
         * the subtitle it appends; its `getLyricsBySongId` already returns every lyric `getLyrics`
         * could find. So on Navidrome the fallback only runs when that endpoint is gone, with the
         * title as reported. Other servers report the tag title and get the fallback as usual.
         */
        fun legacyLyricsQuery(
            capabilities: ServerCapabilities?,
            structuredEndpointMissing: Boolean,
            song: Song
        ): LegacyLyricsQuery? {
            val structuredCoversLegacy = capabilities?.isNavidrome == true &&
                capabilities.lyricsSource != SubsonicLyricsSource.LEGACY &&
                !structuredEndpointMissing
            if (structuredCoversLegacy || song.title.isBlank()) return null
            return LegacyLyricsQuery(artist = song.artist, title = song.title)
        }
    }
}
