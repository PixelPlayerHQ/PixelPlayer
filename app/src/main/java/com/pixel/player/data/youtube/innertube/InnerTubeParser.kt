package com.pixel.player.data.youtube.innertube

import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeItemPage
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeAlbum
import com.pixel.player.data.youtube.model.YouTubeAlbumRef
import com.pixel.player.data.youtube.model.YouTubeArtist
import com.pixel.player.data.youtube.model.YouTubeArtistPage
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubeBrowseTarget
import com.pixel.player.data.youtube.model.YouTubeCollectionPage
import com.pixel.player.data.youtube.model.YouTubeFeed
import com.pixel.player.data.youtube.model.YouTubeItem
import com.pixel.player.data.youtube.model.YouTubeMood
import com.pixel.player.data.youtube.model.YouTubePlaylist
import com.pixel.player.data.youtube.model.YouTubeSearchFilter
import com.pixel.player.data.youtube.model.YouTubeSearchPage
import com.pixel.player.data.youtube.model.YouTubeShelf
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.data.youtube.model.YouTubeTrackPage
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Reads the pages of the YouTube Music website. An item it can't make sense of is left out, such
 * as a podcast or a live stream; a page without anything it knows is [YouTubeProblem.CHANGED].
 *
 * Texts come in the language of the request, so nothing here depends on words: what a text means
 * follows from the page it links to and from its place.
 */
internal object InnerTubeParser {

    // region Pages

    fun search(page: JsonObject, filter: YouTubeSearchFilter): YouTubeSearchPage {
        val sections = sectionList(page)["contents"].items
        requireKnown(sections, SEARCH_SECTIONS)
        val card = sections.firstNotNullOfOrNull { it["musicCardShelfRenderer"] }
        val topResult = card?.let(::cardItem)
        val isAll = filter == YouTubeSearchFilter.ALL
        val rows = sections.flatMap { section ->
            val cardRows = section["musicCardShelfRenderer"]["contents"]
            if (cardRows != null) {
                // The songs below an artist don't repeat the name.
                val artist = (topResult as? YouTubeArtist)?.let { YouTubeArtistRef(it.title, it.browseId) }
                items(cardRows.items, listOfNotNull(artist), isTyped = artist != null)
            } else {
                val list = section["musicShelfRenderer"] ?: section["itemSectionRenderer"]
                items(list["contents"].items, isTyped = isAll)
            }
        }
        return YouTubeSearchPage(
            topResult = topResult.takeIf { isAll },
            items = rows.filter { filter.accepts(it) }.distinctBy { it::class to it.id },
            continuation = sections.firstNotNullOfOrNull { it["musicShelfRenderer"] }?.let(::continuation),
        )
    }

    fun searchMore(page: JsonObject, filter: YouTubeSearchFilter): YouTubeSearchPage {
        val more = more(page)
        return YouTubeSearchPage(
            items = items(more.rows).filter { filter.accepts(it) }.distinctBy { it::class to it.id },
            continuation = more.continuation,
        )
    }

    /** The playlists, albums or artists of an account, as a grid of covers or a list of rows. */
    fun library(page: JsonObject): YouTubeItemPage {
        val sections = sectionList(page)["contents"].items
        if (isSignInPrompt(sections)) signedOut()
        // A library with nothing in it has no sections, or one with a message.
        if (sections.isNotEmpty()) requireKnown(sections, SHELVES)
        val list = (sections + sections.flatMap { it["itemSectionRenderer"]["contents"].items })
            .firstNotNullOfOrNull { it["gridRenderer"] ?: it["musicShelfRenderer"] }
        return YouTubeItemPage(libraryItems(rows(list)), continuation(list))
    }

    fun libraryMore(page: JsonObject): YouTubeItemPage {
        val more = more(page)
        return YouTubeItemPage(libraryItems(more.rows), more.continuation)
    }

    private fun libraryItems(rows: List<JsonElement>): List<YouTubeItem> =
        items(rows).filter { it.id !in AUTO_PLAYLISTS }.distinctBy { it::class to it.id }

    /** Whether the answer is for nobody in particular, although the request was signed. */
    fun isSignedOut(page: JsonObject): Boolean {
        val context = page["responseContext"]
        context["mainAppWebResponseContext"]["loggedOut"].string?.let { return it == "true" }
        return context["serviceTrackingParams"].items.any { service ->
            service["params"].items.any { it["key"].string == "logged_in" && it["value"].string == "0" }
        }
    }

    private fun isSignInPrompt(sections: List<JsonElement>): Boolean = sections.any { section ->
        section["itemSectionRenderer"]["contents"].items.any {
            it["messageRenderer"]["button"]["buttonRenderer"]["navigationEndpoint"]["signInEndpoint"] != null
        }
    }

    fun feed(page: JsonObject): YouTubeFeed {
        val isCollection = page["contents"]["twoColumnBrowseResultsRenderer"] != null
        val list = if (isCollection) secondaryList(page) else sectionList(page)
        val sections = list["contents"].items
        if (isSignInPrompt(sections)) signedOut()
        requireKnown(sections, SHELVES)
        val header = if (isCollection) collectionHeader(page) else page["header"]["musicHeaderRenderer"]
        val title = header["title"].text
        return YouTubeFeed(
            shelves = sections.mapNotNull { shelf(it, title) },
            // A page that is one long list goes on inside of it. What follows the list of a
            // playlist are suggestions.
            continuation = sections.singleOrNull()?.let { continuation(body(it)) }
                ?: continuation(list).takeUnless { isCollection },
        )
    }

    fun feedMore(page: JsonObject): YouTubeFeed {
        val list = page["continuationContents"]["sectionListContinuation"]
        if (list != null) {
            return YouTubeFeed(list["contents"].items.mapNotNull { shelf(it, null) }, continuation(list))
        }
        val more = more(page)
        val items = items(more.rows)
        return YouTubeFeed(
            shelves = if (items.isEmpty()) emptyList() else listOf(YouTubeShelf("", items)),
            continuation = more.continuation,
        )
    }

    fun moods(page: JsonObject): List<YouTubeMood> {
        val grids = sectionList(page)["contents"].items.mapNotNull { it["gridRenderer"] }
        val moods = grids.flatMap { it["items"].items }.mapNotNull { item ->
            val button = item["musicNavigationButtonRenderer"]
            YouTubeMood(
                title = button["buttonText"].text ?: return@mapNotNull null,
                target = target(button["clickCommand"]) ?: return@mapNotNull null,
                colorArgb = (button["solid"]["leftStripeColor"] as? JsonPrimitive)?.longOrNull?.toInt(),
            )
        }
        if (moods.isEmpty()) changed("no moods")
        return moods
    }

    fun collection(page: JsonObject, browseId: String): YouTubeCollectionPage {
        val sections = secondaryList(page)["contents"].items
        val header = collectionHeader(page)
        val list = sections.firstNotNullOfOrNull { it["musicPlaylistShelfRenderer"] ?: it["musicShelfRenderer"] }
        if (header == null && list == null) changed("neither a header nor tracks")
        val album = if (browseId.startsWith(ALBUM_PREFIX)) album(header, browseId) else null
        val tracks = list["contents"].items.let { items(it, album?.artists.orEmpty()) }.filterIsInstance<YouTubeTrack>()
        return YouTubeCollectionPage(
            header = album ?: playlist(header, browseId, tracks),
            description = header["description"]["musicDescriptionShelfRenderer"]["description"].text,
            tracks = if (album == null) {
                tracks
            } else {
                val ref = YouTubeAlbumRef(album.title, browseId)
                tracks.map { it.copy(album = ref, thumbnailUrl = album.thumbnailUrl ?: it.thumbnailUrl) }
            },
            continuation = list?.let(::continuation),
            shelves = sections.filter { body(it) !== list }.mapNotNull { shelf(it, null) },
        )
    }

    fun collectionMore(page: JsonObject): YouTubeTrackPage {
        val more = more(page)
        return YouTubeTrackPage(items(more.rows).filterIsInstance<YouTubeTrack>(), more.continuation)
    }

    /**
     * The playlist with the recordings of an album. Without an account the page of the album
     * itself lists the music videos of its songs where there are any.
     */
    fun recordingsId(albumPage: JsonObject): String? =
        albumPage["microformat"]["microformatDataRenderer"]["urlCanonical"].string
            ?.substringAfter("list=", "")?.substringBefore('&')
            ?.takeIf { it.startsWith("OLAK5uy_") }
            ?.let { PLAYLIST_PREFIX + it }

    /** [album] with the videos among its tracks replaced by the same songs of [recordings]. */
    fun withRecordings(album: YouTubeCollectionPage, recordings: List<YouTubeTrack>): YouTubeCollectionPage {
        val isSameList = album.tracks.size == recordings.size
        return album.copy(
            tracks = album.tracks.mapIndexed { index, track ->
                if (!track.isVideo) return@mapIndexed track
                val samePlace = recordings.getOrNull(index)
                val recording = samePlace?.takeIf { it.title == track.title }
                    ?: recordings.firstOrNull { it.title == track.title }
                    ?: samePlace?.takeIf { isSameList }
                if (recording == null || recording.isVideo) {
                    track
                } else {
                    track.copy(
                        videoId = recording.videoId,
                        title = recording.title,
                        durationMs = recording.durationMs.takeIf { it > 0 } ?: track.durationMs,
                        isVideo = false,
                    )
                }
            },
        )
    }

    fun artist(page: JsonObject, browseId: String): YouTubeArtistPage {
        val sections = sectionList(page)["contents"].items
        val header = page["header"]["musicImmersiveHeaderRenderer"]
            ?: page["header"]["musicVisualHeaderRenderer"]
            ?: page["header"]["musicHeaderRenderer"]
        val artist = YouTubeArtist(
            browseId = browseId,
            title = header["title"].text ?: changed("an artist without a name"),
            subtitle = header["monthlyListenerCount"].text,
            thumbnailUrl = thumbnail(header["thumbnail"] ?: header["foregroundThumbnail"]),
        )
        val top = sections.firstNotNullOfOrNull { it["musicShelfRenderer"] }
        return YouTubeArtistPage(
            artist = artist,
            description = header["description"].text
                ?: sections.firstNotNullOfOrNull { it["musicDescriptionShelfRenderer"] }["description"].text,
            topTracks = items(top["contents"].items, listOf(YouTubeArtistRef(artist.title, browseId)))
                .filterIsInstance<YouTubeTrack>(),
            allTracks = target(top["bottomEndpoint"]),
            shelves = sections.filter { it["musicShelfRenderer"] == null }.mapNotNull { shelf(it, null) },
        )
    }

    fun radio(page: JsonObject): YouTubeTrackPage {
        val queue = page["contents"]["singleColumnMusicWatchNextResultsRenderer"]["tabbedRenderer"]
            .get("watchNextTabbedResultsRenderer")["tabs"][0]["tabRenderer"]["content"]["musicQueueRenderer"]
            ?: missing(page, "no queue")
        val panel = queue["content"]["playlistPanelRenderer"]
            ?: throw YouTubeException(YouTubeProblem.UNAVAILABLE, "No station for this song")
        return queuePage(panel)
    }

    fun radioMore(page: JsonObject): YouTubeTrackPage =
        queuePage(page["continuationContents"]["playlistPanelContinuation"] ?: missing(page, "no queue"))

    private fun queuePage(panel: JsonElement): YouTubeTrackPage {
        val rows = panel["contents"].items
        val tracks = rows.mapNotNull { row ->
            val video = row["playlistPanelVideoRenderer"]
                ?: row["playlistPanelVideoWrapperRenderer"]["primaryRenderer"]["playlistPanelVideoRenderer"]
            video?.let(::panelTrack)
        }
        if (tracks.isEmpty() && rows.isNotEmpty()) changed("no song in the queue is readable")
        return YouTubeTrackPage(tracks, continuation(panel))
    }

    // endregion
    // region Lists

    private fun sectionList(page: JsonObject): JsonElement {
        val contents = page["contents"]
        val columns = contents["singleColumnBrowseResultsRenderer"]
            ?: contents["tabbedSearchResultsRenderer"]
            ?: contents["twoColumnBrowseResultsRenderer"]
        return columns["tabs"][0]["tabRenderer"]["content"]["sectionListRenderer"]
            ?: contents["sectionListRenderer"]
            ?: missing(page, "no sections")
    }

    private fun secondaryList(page: JsonObject): JsonElement =
        page["contents"]["twoColumnBrowseResultsRenderer"]["secondaryContents"]["sectionListRenderer"]
            ?: if (isSignInPrompt(sectionList(page)["contents"].items)) signedOut() else missing(page, "no second column")

    private fun collectionHeader(page: JsonObject): JsonElement? =
        sectionList(page)["contents"].items.firstNotNullOfOrNull { section ->
            section["musicResponsiveHeaderRenderer"]
                ?: section["musicEditablePlaylistDetailHeaderRenderer"]["header"]["musicResponsiveHeaderRenderer"]
        }

    private class More(val rows: List<JsonElement>, val continuation: String?)

    /** The next rows of a list, which come in one of two shapes. */
    private fun more(page: JsonObject): More {
        val list = MORE_LISTS.firstNotNullOfOrNull { page["continuationContents"][it] }
        if (list != null) return More(rows(list), continuation(list))
        val rows = page["onResponseReceivedActions"].items
            .firstNotNullOfOrNull { it["appendContinuationItemsAction"]["continuationItems"] }
            ?: missing(page, "no further rows")
        return More(rows.items, token(rows.items))
    }

    private fun continuation(list: JsonElement?): String? {
        val next = list["continuations"][0]
        return (next["nextContinuationData"] ?: next["nextRadioContinuationData"])["continuation"].string
            ?: token(rows(list))
    }

    private fun rows(list: JsonElement?): List<JsonElement> = list["contents"].items.ifEmpty { list["items"].items }

    private fun token(rows: List<JsonElement>): String? {
        val endpoint = rows.lastOrNull()["continuationItemRenderer"]["continuationEndpoint"]
        return endpoint["continuationCommand"]["token"].string
            // Sometimes one of several commands, next to one that refreshes the votes of a playlist.
            ?: endpoint["commandExecutorCommand"]["commands"].items.firstNotNullOfOrNull { command ->
                command["continuationCommand"]
                    ?.takeIf { it["request"].string == "CONTINUATION_REQUEST_TYPE_BROWSE" }["token"].string
            }
    }

    /** What is inside of `{"musicShelfRenderer": {…}}` and the like. */
    private fun body(section: JsonElement): JsonElement? = (section as? JsonObject)?.values?.firstOrNull()

    private fun shelf(section: JsonElement, pageTitle: String?): YouTubeShelf? {
        val name = (section as? JsonObject)?.keys?.firstOrNull()?.takeIf { it in SHELVES } ?: return null
        val body = body(section)
        val header = body["header"]["musicCarouselShelfBasicHeaderRenderer"] ?: body["header"]["gridHeaderRenderer"]
        val items = items(body[if (name == "gridRenderer") "items" else "contents"].items)
        if (items.isEmpty()) return null
        return YouTubeShelf(
            title = (header ?: body)["title"].text ?: pageTitle.orEmpty(),
            items = items.distinctBy { it::class to it.id },
            more = target(header["moreContentButton"]["buttonRenderer"]["navigationEndpoint"])
                ?: target(body["bottomEndpoint"]),
        )
    }

    /**
     * @param artists those of the tracks that don't name any
     * @param isTyped the second line of each row starts with its type, as in "Song • Daft Punk"
     */
    private fun items(
        rows: List<JsonElement>,
        artists: List<YouTubeArtistRef> = emptyList(),
        isTyped: Boolean = false,
    ): List<YouTubeItem> = rows.mapNotNull { entry ->
        entry["musicResponsiveListItemRenderer"]?.let { rowItem(it, artists, isTyped) }
            ?: entry["musicTwoRowItemRenderer"]?.let(::tileItem)
    }

    // endregion
    // region Items

    /** A row of a list. */
    private fun rowItem(row: JsonElement, artists: List<YouTubeArtistRef>, isTyped: Boolean): YouTubeItem? {
        if (row["musicItemRendererDisplayPolicy"].string == UNPLAYABLE || isLive(row["badges"])) return null
        val columns = row["flexColumns"].items
            .map { it["musicResponsiveListItemFlexColumnRenderer"]["text"] }
        val titleRun = columns.firstOrNull()["runs"][0]
        val title = columns.firstOrNull().text ?: return null
        val thumbnail = thumbnail(row["thumbnail"])
        val isExplicit = isExplicit(row["badges"])
        val line = parts(columns.getOrNull(1))

        row["navigationEndpoint"]["browseEndpoint"]?.let { page ->
            return linkedPage(page, title, line, thumbnail, isExplicit)
        }
        // The title of a podcast episode links to a page instead of the song.
        if (titleRun["navigationEndpoint"]["browseEndpoint"] != null) return null
        val watch = row["overlay"]["musicItemThumbnailOverlayRenderer"]["content"]["musicPlayButtonRenderer"]
            .get("playNavigationEndpoint")["watchEndpoint"]
            ?: titleRun["navigationEndpoint"]["watchEndpoint"]
        val duration = row["fixedColumns"][0]["musicResponsiveListItemFixedColumnRenderer"]["text"].text
        return YouTubeTrack(
            videoId = row["playlistItemData"]["videoId"].string ?: watch["videoId"].string ?: return null,
            title = title,
            artists = trackArtists(line, isTyped).ifEmpty { artists },
            album = columns.drop(1).firstNotNullOfOrNull { album(parts(it)) },
            durationMs = duration?.let(::durationMs) ?: line.firstNotNullOfOrNull { it.durationMs } ?: 0L,
            thumbnailUrl = thumbnail,
            isExplicit = isExplicit,
            isVideo = isVideo(watch),
            trackNumber = row["index"].text?.toIntOrNull() ?: 0,
        )
    }

    /** A cover with two lines below. */
    private fun tileItem(tile: JsonElement): YouTubeItem? {
        if (isLive(tile["subtitleBadges"])) return null
        return linked(
            endpoint = tile["navigationEndpoint"],
            title = tile["title"].text ?: return null,
            line = parts(tile["subtitle"]),
            thumbnail = thumbnail(tile["thumbnailRenderer"]),
            isExplicit = isExplicit(tile["subtitleBadges"]),
            isTyped = false,
        )
    }

    /** The best match of a search. */
    private fun cardItem(card: JsonElement): YouTubeItem? {
        if (isLive(card["subtitleBadges"])) return null
        return linked(
            endpoint = card["title"]["runs"][0]["navigationEndpoint"] ?: card["onTap"],
            title = card["title"].text ?: return null,
            line = parts(card["subtitle"]),
            thumbnail = thumbnail(card["thumbnail"]),
            isExplicit = isExplicit(card["subtitleBadges"]),
            isTyped = true,
        )
    }

    private fun linked(
        endpoint: JsonElement?,
        title: String,
        line: List<Part>,
        thumbnail: String?,
        isExplicit: Boolean,
        isTyped: Boolean,
    ): YouTubeItem? {
        endpoint["browseEndpoint"]?.let { return linkedPage(it, title, line, thumbnail, isExplicit) }
        val watch = endpoint["watchEndpoint"]
        return YouTubeTrack(
            videoId = watch["videoId"].string ?: return null,
            title = title,
            artists = trackArtists(line, isTyped),
            album = album(line),
            durationMs = line.firstNotNullOfOrNull { it.durationMs } ?: 0L,
            thumbnailUrl = thumbnail,
            isExplicit = isExplicit,
            isVideo = isVideo(watch),
        )
    }

    /** An album, a playlist or an artist, whichever [endpoint] leads to. */
    private fun linkedPage(
        endpoint: JsonElement,
        title: String,
        line: List<Part>,
        thumbnail: String?,
        isExplicit: Boolean,
    ): YouTubeItem? {
        val id = endpoint["browseId"].string ?: return null
        return when {
            id.startsWith(ALBUM_PREFIX) -> {
                val label = line.firstOrNull()?.takeIf { !it.isLinked && it.year == null }
                YouTubeAlbum(
                    browseId = id,
                    title = title,
                    artists = artists(line - setOfNotNull(label)),
                    typeLabel = label?.text,
                    year = line.firstNotNullOfOrNull { it.year },
                    thumbnailUrl = thumbnail,
                    isExplicit = isExplicit,
                )
            }
            id.startsWith(PLAYLIST_PREFIX) ->
                YouTubePlaylist(id, title, line.joinToString(BULLET) { it.text }.ifEmpty { null }, thumbnail)
            // The songs of an artist in the library. Without the prefix it is the artist.
            id.startsWith(LIBRARY_ARTIST_PREFIX + CHANNEL_PREFIX) ->
                YouTubeArtist(id.removePrefix(LIBRARY_ARTIST_PREFIX), title, line.lastOrNull()?.text, thumbnail)
            pageType(endpoint) == ARTIST_PAGE ->
                YouTubeArtist(id, title, line.lastOrNull()?.text, thumbnail)
            else -> null
        }
    }

    private fun album(header: JsonElement?, browseId: String): YouTubeAlbum {
        val line = parts(header["subtitle"])
        return YouTubeAlbum(
            browseId = browseId,
            title = header["title"].text ?: changed("an album without a title"),
            artists = artists(parts(header["straplineTextOne"])),
            typeLabel = line.firstOrNull()?.takeIf { it.year == null }?.text,
            year = line.firstNotNullOfOrNull { it.year },
            thumbnailUrl = thumbnail(header["thumbnail"]),
            isExplicit = isExplicit(header["subtitleBadge"]),
        )
    }

    private fun playlist(header: JsonElement?, browseId: String, tracks: List<YouTubeTrack>): YouTubePlaylist {
        val owner = header["facepile"]["avatarStackViewModel"]["text"]["content"].string?.cleanText()
        val facts = (header["secondSubtitle"].text?.let { header["secondSubtitle"] } ?: header["subtitle"])
            .let(::parts).map { it.text }
        return YouTubePlaylist(
            browseId = browseId,
            // The recordings of an album have no header of their own.
            title = header["title"].text ?: tracks.firstOrNull()?.album?.title
                ?: changed("a playlist without a title"),
            subtitle = (listOfNotNull(owner) + facts).joinToString(BULLET).ifEmpty { null },
            thumbnailUrl = thumbnail(header["thumbnail"]) ?: tracks.firstOrNull()?.thumbnailUrl,
        )
    }

    private fun panelTrack(video: JsonElement): YouTubeTrack? {
        if (video["unplayableText"] != null || isLive(video["badges"])) return null
        val line = parts(video["longBylineText"] ?: video["shortBylineText"])
        return YouTubeTrack(
            videoId = video["videoId"].string ?: return null,
            title = video["title"].text ?: return null,
            artists = trackArtists(line, isTyped = false),
            album = album(line),
            durationMs = video["lengthText"].text?.let(::durationMs) ?: 0L,
            thumbnailUrl = largest(video["thumbnail"]["thumbnails"]),
            isExplicit = isExplicit(video["badges"]),
            isVideo = isVideo(video["navigationEndpoint"]["watchEndpoint"]),
        )
    }

    // endregion
    // region Texts

    /** What stands between two bullets of a line such as "Song • Daft Punk & Todd Edwards • 4:40". */
    private class Part(val runs: List<JsonElement>) {
        val text: String = runs.joinToString("") { it["text"].string.orEmpty() }.cleanText()
        val isLinked: Boolean get() = runs.any { link(it) != null }
        val hasArtist: Boolean get() = runs.any { artistId(it) != null }
        val durationMs: Long? get() = if (isLinked) null else durationMs(text)

        /** "2013", and in some languages "2013年" or the like. */
        val year: Int?
            get() = text.takeIf { !isLinked && it.length <= MAX_YEAR_LENGTH && it.firstOrNull()?.isDigit() == true }
                ?.filter(Char::isDigit)?.takeIf { it.length == 4 }?.toIntOrNull()

        /** Every other run is a comma or an "&", whatever the language. */
        fun artists(): List<YouTubeArtistRef> = runs.filterIndexed { index, _ -> index % 2 == 0 }.mapNotNull { run ->
            val name = run["text"].string?.cleanText()?.ifEmpty { null } ?: return@mapNotNull null
            val page = artistId(run)
            YouTubeArtistRef(if (page == null) name else artistOfChannel(name), page)
        }
    }

    private fun parts(text: JsonElement?): List<Part> {
        val runs = text["runs"].items
        if (runs.isEmpty()) return emptyList()
        val parts = ArrayList<Part>()
        var start = 0
        for (index in 0..runs.size) {
            if (index < runs.size && runs[index]["text"].string?.trim() !in BULLETS) continue
            if (index > start) parts += Part(runs.subList(start, index))
            start = index + 1
        }
        return parts.filter { it.text.isNotEmpty() }
    }

    /** The artists of an album, whose [line] has no type any more. */
    private fun artists(line: List<Part>): List<YouTubeArtistRef> =
        (line.firstOrNull { it.hasArtist } ?: line.firstOrNull { !it.isLinked && it.year == null })
            ?.artists().orEmpty()

    /** An artist without a page is plain text, and always the first one after the type. */
    private fun trackArtists(line: List<Part>, isTyped: Boolean): List<YouTubeArtistRef> {
        val part = line.firstOrNull { it.hasArtist }
            ?: line.getOrNull(if (isTyped) 1 else 0)?.takeIf { !it.isLinked && it.durationMs == null }
        return part?.artists().orEmpty()
    }

    private fun album(line: List<Part>): YouTubeAlbumRef? = line.firstNotNullOfOrNull { part ->
        val id = part.runs.firstNotNullOfOrNull { run -> link(run)["browseId"].string }
        id?.takeIf { it.startsWith(ALBUM_PREFIX) }?.let { YouTubeAlbumRef(part.text, it) }
    }

    private fun link(run: JsonElement): JsonElement? = run["navigationEndpoint"]["browseEndpoint"]

    private fun artistId(run: JsonElement): String? =
        link(run)["browseId"].string?.takeIf { it.startsWith(CHANNEL_PREFIX) }

    private fun pageType(endpoint: JsonElement?): String? =
        endpoint["browseEndpointContextSupportedConfigs"]["browseEndpointContextMusicConfig"]["pageType"].string

    private fun target(endpoint: JsonElement?): YouTubeBrowseTarget? {
        val browse = endpoint["browseEndpoint"]
        return YouTubeBrowseTarget(browse["browseId"].string ?: return null, browse["params"].string)
    }

    /** "5:38" or "1:02:03"; Indonesian and some others write "5.38". Null for any other text. */
    internal fun durationMs(text: String): Long? {
        val fields = text.split(':', '.')
        if (fields.size !in 2..3) return null
        var seconds = 0L
        fields.forEachIndexed { index, field ->
            if (field.isEmpty() || field.length > 3 || !field.all(Char::isDigit)) return null
            if (index > 0 && field.length != 2) return null
            seconds = seconds * 60 + (field.toIntOrNull() ?: return null)
        }
        return seconds * 1000
    }

    // endregion
    // region Marks and pictures

    private fun isExplicit(badges: JsonElement?): Boolean = badges.items.any {
        it["musicInlineBadgeRenderer"]["icon"]["iconType"].string == "MUSIC_EXPLICIT_BADGE"
    }

    private fun isLive(badges: JsonElement?): Boolean =
        badges.items.any { it["liveBadgeRenderer"] != null || it["liveBadge"] != null }

    private fun isVideo(watch: JsonElement?): Boolean {
        val type = watch["watchEndpointMusicSupportedConfigs"]["watchEndpointMusicConfig"]["musicVideoType"].string
        return type != null && type !in RECORDINGS
    }

    private fun thumbnail(holder: JsonElement?): String? = largest(
        (holder["musicThumbnailRenderer"] ?: holder["croppedSquareThumbnailRenderer"])["thumbnail"]["thumbnails"],
    )

    private fun largest(thumbnails: JsonElement?): String? = thumbnails.items
        .maxByOrNull { (it["width"] as? JsonPrimitive)?.longOrNull ?: 0L }["url"].string
        ?.let(::largeSquare)

    /**
     * Google's picture servers cut a picture to the size in its address. Video stills have a
     * signed address and stay as they are.
     */
    internal fun largeSquare(url: String): String {
        if ("googleusercontent.com/" !in url && "ggpht.com/" !in url) return url
        return SIZE.replace(url) { match ->
            if (match.value.startsWith("=s")) "=s$THUMBNAIL_PX" else "=w$THUMBNAIL_PX-h$THUMBNAIL_PX"
        }
    }

    // endregion

    private fun YouTubeSearchFilter.accepts(item: YouTubeItem): Boolean = when (this) {
        YouTubeSearchFilter.ALL -> true
        YouTubeSearchFilter.SONGS -> item is YouTubeTrack
        YouTubeSearchFilter.ALBUMS -> item is YouTubeAlbum
        YouTubeSearchFilter.ARTISTS -> item is YouTubeArtist
        YouTubeSearchFilter.PLAYLISTS -> item is YouTubePlaylist
    }

    private fun requireKnown(sections: List<JsonElement>, known: Set<String>) {
        if (sections.none { section -> (section as? JsonObject)?.keys?.any { it in known } == true }) {
            changed("no known section")
        }
    }

    /** YouTube answers with an empty page for what does not exist or is not offered here. */
    private fun missing(page: JsonObject, what: String): Nothing =
        if (PAGE_ROOTS.none { it in page }) {
            throw YouTubeException(YouTubeProblem.UNAVAILABLE, "An empty page")
        } else {
            changed(what)
        }

    private fun signedOut(): Nothing =
        throw YouTubeException(YouTubeProblem.SIGNED_OUT, "YouTube asks to sign in")

    private fun changed(what: String): Nothing =
        throw YouTubeException(YouTubeProblem.CHANGED, "Unknown page: $what")

    private const val ALBUM_PREFIX = "MPREb_"
    private const val PLAYLIST_PREFIX = "VL"
    private const val CHANNEL_PREFIX = "UC"
    private const val LIBRARY_ARTIST_PREFIX = "MPLA"
    private const val ARTIST_PAGE = "MUSIC_PAGE_TYPE_ARTIST"
    private const val UNPLAYABLE = "MUSIC_ITEM_RENDERER_DISPLAY_POLICY_GREY_OUT"
    private const val BULLET = " • "
    private const val MAX_YEAR_LENGTH = 8
    const val THUMBNAIL_PX = 544

    /** Liked songs, which has its own place, and two that only hold podcast episodes. */
    private val AUTO_PLAYLISTS = setOf(YouTubeAccounts.LIKED_SONGS, "VLSE", "VLRDPN")
    private val BULLETS = setOf("•", "·")
    private val SIZE = Regex("=(?:w\\d+-h\\d+|s\\d+)(?=-|$)")
    private val RECORDINGS = setOf("MUSIC_VIDEO_TYPE_ATV", "MUSIC_VIDEO_TYPE_PRIVATELY_OWNED_TRACK")
    private val PAGE_ROOTS = setOf("contents", "continuationContents", "onResponseReceivedActions")
    private val SHELVES = setOf(
        "musicCarouselShelfRenderer",
        "gridRenderer",
        "musicShelfRenderer",
        "musicPlaylistShelfRenderer",
        "itemSectionRenderer",
    )
    private val SEARCH_SECTIONS = setOf("musicCardShelfRenderer", "musicShelfRenderer", "itemSectionRenderer")
    private val MORE_LISTS = listOf(
        "musicShelfContinuation",
        "musicPlaylistShelfContinuation",
        "gridContinuation",
    )
}
