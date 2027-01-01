package com.pixel.player.data.youtube.innertube

import android.os.SystemClock
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeArtistPage
import com.pixel.player.data.youtube.model.YouTubeBrowseTarget
import com.pixel.player.data.youtube.model.YouTubeCollectionPage
import com.pixel.player.data.youtube.model.YouTubeFeed
import com.pixel.player.data.youtube.model.YouTubeMood
import com.pixel.player.data.youtube.model.YouTubeSearchFilter
import com.pixel.player.data.youtube.model.YouTubeSearchPage
import com.pixel.player.data.youtube.model.YouTubeTrackPage
import com.pixel.player.di.DispatcherProvider
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The catalog of the YouTube Music website. */
@Singleton
class InnerTubeCatalog @Inject constructor(
    private val client: InnerTubeClient,
    private val dispatchers: DispatcherProvider,
) : YouTubeMusicCatalog {

    private val home = Cached { browse("FEmusic_home", parse = InnerTubeParser::feed) }
    private val moods = Cached { browse("FEmusic_moods_and_genres", parse = InnerTubeParser::moods) }

    override suspend fun search(query: String, filter: YouTubeSearchFilter): YouTubeSearchPage =
        ask("search", "query" to query, "params" to filter.params) { InnerTubeParser.search(it, filter) }

    override suspend fun searchMore(continuation: String, filter: YouTubeSearchFilter): YouTubeSearchPage =
        ask("search", "continuation" to continuation) { InnerTubeParser.searchMore(it, filter) }

    override suspend fun home(): YouTubeFeed = home.get()

    override suspend fun homeMore(continuation: String): YouTubeFeed =
        ask("browse", "continuation" to continuation, parse = InnerTubeParser::feedMore)

    override suspend fun moods(): List<YouTubeMood> = moods.get()

    override suspend fun browse(target: YouTubeBrowseTarget): YouTubeFeed =
        browse(target.browseId, target.params, InnerTubeParser::feed)

    override suspend fun collection(browseId: String): YouTubeCollectionPage {
        val (page, recordingsId) = browse(browseId) { answer ->
            val page = InnerTubeParser.collection(answer, browseId)
            page to if (page.tracks.any { it.isVideo }) InnerTubeParser.recordingsId(answer) else null
        }
        if (recordingsId == null) return page
        val recordings = try {
            browse(recordingsId) { InnerTubeParser.collection(it, recordingsId) }
        } catch (_: YouTubeException) {
            // The videos play too.
            return page
        }
        return InnerTubeParser.withRecordings(page, recordings.tracks)
    }

    override suspend fun collectionMore(continuation: String): YouTubeTrackPage =
        ask("browse", "continuation" to continuation, parse = InnerTubeParser::collectionMore)

    override suspend fun artist(browseId: String): YouTubeArtistPage =
        browse(browseId) { InnerTubeParser.artist(it, browseId) }

    override suspend fun radio(videoId: String): YouTubeTrackPage =
        ask("next", "videoId" to videoId, "playlistId" to "RDAMVM$videoId", parse = InnerTubeParser::radio)

    override suspend fun radioMore(continuation: String): YouTubeTrackPage =
        ask("next", "continuation" to continuation, parse = InnerTubeParser::radioMore)

    private suspend fun <T> browse(browseId: String, params: String? = null, parse: (JsonObject) -> T): T =
        ask("browse", "browseId" to browseId, "params" to params, parse = parse)

    /** Posts the [fields] that have a value and reads the answer away from the main thread. */
    private suspend fun <T> ask(
        endpoint: String,
        vararg fields: Pair<String, String?>,
        parse: (JsonObject) -> T,
    ): T {
        val body = buildJsonObject { fields.forEach { (key, value) -> if (value != null) put(key, value) } }
        val answer = try {
            client.post(endpoint, InnerTubeClientInfo.WEB_REMIX, body)
        } catch (e: YouTubeException) {
            if (e.problem != YouTubeProblem.BLOCKED) throw e
            client.refreshVisitorData()
            client.post(endpoint, InnerTubeClientInfo.WEB_REMIX, body)
        }
        return withContext(dispatchers.default) { parse(answer) }
    }

    /** Keeps an answer for [CACHE_MS], unless the language changes. */
    private class Cached<T : Any>(private val load: suspend () -> T) {
        private val mutex = Mutex()
        private var value: T? = null
        private var language: String? = null
        private var loadedAt = 0L

        suspend fun get(): T = mutex.withLock {
            val now = SystemClock.elapsedRealtime()
            val wanted = innerTubeLanguage(Locale.getDefault())
            value?.takeIf { language == wanted && now - loadedAt < CACHE_MS } ?: load().also {
                value = it
                language = wanted
                loadedAt = now
            }
        }
    }

    private companion object {
        const val CACHE_MS = 30 * 60_000L

        /** What the website sends for the chips above its search results. */
        val YouTubeSearchFilter.params: String?
            get() = when (this) {
                YouTubeSearchFilter.ALL -> null
                YouTubeSearchFilter.SONGS -> "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"
                YouTubeSearchFilter.ALBUMS -> "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D"
                YouTubeSearchFilter.ARTISTS -> "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D"
                YouTubeSearchFilter.PLAYLISTS -> "EgeKAQQoAEABagoQAxAEEAoQCRAF"
            }
    }
}
