package com.pixel.player.data.keepplaying

import com.pixel.player.data.navidrome.model.NavidromeSong
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.SubsonicException
import kotlinx.coroutines.CancellationException
import timber.log.Timber
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import javax.inject.Inject
import javax.inject.Singleton

/** The Subsonic song a queue ends with, as the server knows it. */
data class SubsonicRadioSeed(
    val songId: String,
    val artistId: String?,
    val artistName: String?,
    val genre: String?,
)

/** A song the server offered; [isSimilar] when it came from a similar-songs list, not a fallback. */
data class SubsonicRadioPick(val song: NavidromeSong, val isSimilar: Boolean)

/**
 * Songs to continue after a Subsonic song, from whatever the server offers, in this order:
 * 1. `getSimilarSongs2` for the song's artist,
 * 2. `getSimilarSongs` for the song,
 * 3. the artist's top songs (by id with `topSongsByArtistId`, otherwise by name),
 * 4. random songs of the song's genre.
 *
 * Each step runs only while the songs so far are not enough. Similar songs need an external
 * agent such as Last.fm on Navidrome, gonic and Airsonic and are empty without one; top songs
 * without one are the user's starred songs on Navidrome; random songs work on every server.
 * An endpoint the server answered 404/405/410/501 for is skipped for the rest of the session,
 * and the chain stops on a rejected login (Navidrome locks out repeated failures) or when the
 * server cannot be reached.
 */
@Singleton
class SubsonicRadioSource @Inject constructor() {
    private class Step(
        val endpoint: String,
        val isSimilar: Boolean,
        val fetch: suspend (count: Int) -> Result<List<NavidromeSong>>,
    )

    /**
     * Songs from the chain on the server of [api] (the seed's account), in chain order without
     * duplicates, that pass [accept]. Stops after the first step whose results make [isEnough] true.
     */
    suspend fun similarTo(
        api: NavidromeApiService,
        seed: SubsonicRadioSeed,
        accept: (NavidromeSong) -> Boolean,
        isEnough: (List<SubsonicRadioPick>) -> Boolean,
        fetchCount: Int = FETCH_COUNT,
    ): List<SubsonicRadioPick> {
        val collected = LinkedHashMap<String, SubsonicRadioPick>()
        for (step in stepsFor(api, seed)) {
            if (api.isEndpointMissing(step.endpoint)) continue
            val result = step.fetch(fetchCount)
            val songs = result.getOrNull()
            if (songs == null) {
                val error = result.exceptionOrNull()
                if (error is CancellationException) throw error
                if (stopsChain(error)) {
                    Timber.tag(TAG).w("Similar songs stopped at %s: %s", step.endpoint, error?.message)
                    break
                }
                Timber.tag(TAG).d("Similar songs: %s failed: %s", step.endpoint, error?.message)
                continue
            }
            for (song in songs) {
                if (song.id.isEmpty() || song.id == seed.songId || song.id in collected) continue
                if (accept(song)) collected[song.id] = SubsonicRadioPick(song, step.isSimilar)
            }
            val soFar = collected.values.toList()
            if (isEnough(soFar)) return soFar
        }
        return collected.values.toList()
    }

    private fun stepsFor(api: NavidromeApiService, seed: SubsonicRadioSeed): List<Step> = buildList {
        seed.artistId?.let { artistId ->
            add(Step(ENDPOINT_SIMILAR_2, isSimilar = true) { count -> api.getSimilarSongs2(artistId, count) })
        }
        add(Step(ENDPOINT_SIMILAR, isSimilar = true) { count -> api.getSimilarSongs(seed.songId, count) })
        if (seed.artistId != null || seed.artistName != null) {
            add(Step(ENDPOINT_TOP_SONGS, isSimilar = false) { count ->
                api.getArtistTopSongs(seed.artistId, seed.artistName, count)
            })
        }
        seed.genre?.let { genre ->
            add(Step(ENDPOINT_RANDOM, isSimilar = false) { count -> api.getRandomSongs(size = count, genre = genre) })
        }
    }

    private fun stopsChain(error: Throwable?): Boolean = when (error) {
        is SubsonicException -> error.isAuthenticationFailure
        is UnknownHostException, is ConnectException, is NoRouteToHostException -> true
        else -> false
    }

    companion object {
        private const val TAG = "SubsonicRadio"

        /** Songs asked of each step: more than a batch, as queued and unknown songs drop out. */
        const val FETCH_COUNT = 50

        internal const val ENDPOINT_SIMILAR_2 = "getSimilarSongs2"
        internal const val ENDPOINT_SIMILAR = "getSimilarSongs"
        internal const val ENDPOINT_TOP_SONGS = "getTopSongs"
        internal const val ENDPOINT_RANDOM = "getRandomSongs"
    }
}
