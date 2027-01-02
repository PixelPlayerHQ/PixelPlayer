package com.pixel.player.data.youtube.innertube

import android.os.SystemClock
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.account.AccountMark
import com.pixel.player.data.youtube.account.YouTubeAccountClient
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

/**
 * The catalog of the YouTube Music website. Only the home page with what it leads on to, and
 * playlists, are asked for with the account; everything else never mentions it.
 */
@Singleton
class InnerTubeCatalog @Inject constructor(
    private val client: InnerTubeClient,
    private val account: YouTubeAccountClient,
    private val dispatchers: DispatcherProvider,
) : YouTubeMusicCatalog {

    private val home = Cached(account::owner) { owner ->
        if (owner == null) {
            browse(HOME, parse = InnerTubeParser::feed)
        } else {
            account.browse(owner, HOME, parse = InnerTubeParser::feed).markedFor(owner)
        }
    }
    private val moods = Cached({ null }) { browse("FEmusic_moods_and_genres", parse = InnerTubeParser::moods) }

    override suspend fun search(query: String, filter: YouTubeSearchFilter): YouTubeSearchPage =
        ask("search", "query" to query, "params" to filter.params) { InnerTubeParser.search(it, filter) }

    override suspend fun searchMore(continuation: String, filter: YouTubeSearchFilter): YouTubeSearchPage =
        ask("search", "continuation" to continuation) { InnerTubeParser.searchMore(it, filter) }

    override suspend fun home(): YouTubeFeed = home.get()

    override suspend fun homeMore(continuation: String): YouTubeFeed {
        val mark = AccountMark.read(continuation)
            ?: return ask("browse", "continuation" to continuation, parse = InnerTubeParser::feedMore)
        return try {
            account.more(mark.owner, mark.value, InnerTubeParser::feedMore).markedFor(mark.owner)
        } catch (e: YouTubeException) {
            if (e.problem != YouTubeProblem.SIGNED_OUT) throw e
            // The feed of an account that is gone ends here. home() has another one.
            YouTubeFeed(emptyList())
        }
    }

    override suspend fun moods(): List<YouTubeMood> = moods.get()

    override suspend fun browse(target: YouTubeBrowseTarget): YouTubeFeed {
        val mark = AccountMark.read(target.browseId)
            ?: return browse(target.browseId, target.params, InnerTubeParser::feed)
        val owner = account.owner() ?: throw YouTubeException(YouTubeProblem.SIGNED_OUT, "The page needs an account")
        if (owner == mark.owner) {
            return account.browse(owner, mark.value, target.params, InnerTubeParser::feed).markedFor(owner)
        }
        // From before the last sign-in: the same kind of page, without what belongs to that account.
        return try {
            account.browse(owner, mark.value, parse = InnerTubeParser::feed).markedFor(owner)
        } catch (e: YouTubeException) {
            if (e.problem != YouTubeProblem.CHANGED) throw e
            throw YouTubeException(YouTubeProblem.UNAVAILABLE, "Not a page of this account", e)
        }
    }

    override suspend fun collection(browseId: String): YouTubeCollectionPage =
        // The songs of an album or an artist are the same for everybody.
        if (browseId.startsWith("VL") && !browseId.startsWith("VLOLAK5uy_")) {
            playlist(browseId)
        } else {
            publicCollection(browseId)
        }

    private suspend fun playlist(browseId: String): YouTubeCollectionPage {
        account.owner()?.let { owner ->
            try {
                val page = account.browse(owner, browseId) { InnerTubeParser.collection(it, browseId) }
                return page.copy(continuation = page.continuation?.let { AccountMark.put(owner, it) })
            } catch (e: YouTubeException) {
                if (e.problem != YouTubeProblem.SIGNED_OUT) throw e
            }
        }
        if (browseId == YouTubeAccounts.LIKED_SONGS) {
            throw YouTubeException(YouTubeProblem.SIGNED_OUT, "The liked songs need an account")
        }
        return try {
            publicCollection(browseId)
        } catch (e: YouTubeException) {
            // To everybody else a private playlist looks as if it did not exist.
            if (e.problem != YouTubeProblem.UNAVAILABLE || !account.isExpired()) throw e
            throw YouTubeException(YouTubeProblem.SIGNED_OUT, "The playlist may need the account", e)
        }
    }

    private suspend fun publicCollection(browseId: String): YouTubeCollectionPage {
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

    override suspend fun collectionMore(continuation: String): YouTubeTrackPage {
        val mark = AccountMark.read(continuation)
            ?: return ask("browse", "continuation" to continuation, parse = InnerTubeParser::collectionMore)
        val page = account.more(mark.owner, mark.value, InnerTubeParser::collectionMore)
        return page.copy(continuation = page.continuation?.let { AccountMark.put(mark.owner, it) })
    }

    override suspend fun artist(browseId: String): YouTubeArtistPage =
        browse(browseId) { InnerTubeParser.artist(it, browseId) }

    override suspend fun radio(videoId: String): YouTubeTrackPage =
        ask("next", "videoId" to videoId, "playlistId" to "RDAMVM$videoId", parse = InnerTubeParser::radio)

    override suspend fun radioMore(continuation: String): YouTubeTrackPage =
        ask("next", "continuation" to continuation, parse = InnerTubeParser::radioMore)

    /** Marks what only the account can go on with: the next page, and the pages behind its shelves. */
    private fun YouTubeFeed.markedFor(owner: String) = YouTubeFeed(
        shelves = shelves.map { shelf ->
            val more = shelf.more?.takeIf { it.browseId.startsWith("FEmusic_") } ?: return@map shelf
            shelf.copy(more = more.copy(browseId = AccountMark.put(owner, more.browseId)))
        },
        continuation = continuation?.let { AccountMark.put(owner, it) },
    )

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

    /** Keeps an answer for [CACHE_MS], unless the language or the account it is for changes. */
    private class Cached<T : Any>(
        private val currentOwner: suspend () -> String?,
        private val load: suspend (owner: String?) -> T,
    ) {
        private val mutex = Mutex()
        private var value: T? = null
        private var owner: String? = null
        private var language: String? = null
        private var loadedAt = 0L

        suspend fun get(): T = mutex.withLock { current() }

        private suspend fun current(): T {
            val now = SystemClock.elapsedRealtime()
            val wantedOwner = currentOwner()
            val wanted = innerTubeLanguage(Locale.getDefault())
            value?.takeIf { owner == wantedOwner && language == wanted && now - loadedAt < CACHE_MS }?.let { return it }
            val loaded = try {
                load(wantedOwner)
            } catch (e: YouTubeException) {
                // Expired, signed out or switched meanwhile: go on with who is signed in now, if anybody.
                if (e.problem != YouTubeProblem.SIGNED_OUT || currentOwner() == wantedOwner) throw e
                return current()
            }
            value = loaded
            owner = wantedOwner
            language = wanted
            loadedAt = now
            return loaded
        }
    }

    private companion object {
        const val CACHE_MS = 30 * 60_000L
        const val HOME = "FEmusic_home"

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
