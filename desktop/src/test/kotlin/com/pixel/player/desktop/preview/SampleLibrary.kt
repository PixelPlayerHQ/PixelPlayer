package com.pixel.player.desktop.preview

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.desktop.library.CoverImages
import com.pixel.player.desktop.library.Covers
import com.pixel.player.desktop.library.FolderContent
import com.pixel.player.desktop.library.Library
import com.pixel.player.desktop.library.LibraryState
import com.pixel.player.desktop.library.TrackColumn
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.library.TrackSort
import com.pixel.player.desktop.library.isInFolder
import com.pixel.player.desktop.model.Album
import com.pixel.player.desktop.model.Artist
import com.pixel.player.desktop.model.AudioFormat
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.server.ServerPath
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** The songs of `design/mock` in the order, with the favorites and the lyrics that the design shows. */
class SampleLibrary(private val mock: Path, copies: Int = 1) : Library {
    private val sources: List<JsonObject> =
        Json.parseToJsonElement(Files.readString(mock.resolve("tracks.json"))).jsonArray.map { it.jsonObject }

    private val order = DesignOrder + sources.indices.filter { it !in DesignOrder }
    private val coverFiles = HashMap<Long, Path>()

    /** Ids are the places in `tracks.json`, so that they match those in `mock.js`. */
    val all: List<Track>
    val boutIt: Track

    init {
        val albumIds = HashMap<String, Long>()
        val albumCovers = HashMap<Long, Path>()
        fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
        for (index in order) {
            val source = sources[index]
            val albumId = albumIds.getOrPut(source.text("artist") + "\u0000" + source.text("album")) { index.toLong() }
            val cover = source.text("cover")
            if (cover.isNotEmpty()) {
                coverFiles[index.toLong()] = mock.resolve(cover)
                albumCovers.putIfAbsent(albumId, mock.resolve(cover))
            }
        }
        val tracks = order.mapIndexed { place, index ->
            val source = sources[index]
            Track(
                id = index.toLong(),
                path = "${folderOf(place, source.text("artist"))}/${source.text("title").replace('/', ':')}.${source.text("codec")}",
                title = source.text("title"),
                artist = source.text("artist"),
                album = source.text("album"),
                albumArtist = source.text("artist"),
                albumId = albumIds.getValue(source.text("artist") + "\u0000" + source.text("album")),
                trackNumber = source.text("track").toIntOrNull() ?: 0,
                discNumber = 1,
                year = source.text("year").take(4).toIntOrNull() ?: 0,
                genre = "",
                durationMs = (source.text("sec").toLongOrNull() ?: 0) * 1000,
                format = AudioFormat(source.text("codec"), source.text("rate").toIntOrNull() ?: 0, source.text("bits").toIntOrNull() ?: 0, 0, 2),
                replayGainTrackDb = null,
                replayGainAlbumDb = null,
                addedAtMs = (order.size - place).toLong(),
                hasCover = index.toLong() in coverFiles,
            )
        }
        all = if (copies == 1) {
            tracks
        } else {
            List(tracks.size * copies) { place ->
                val track = tracks[place % tracks.size]
                if (place < tracks.size) return@List track
                val id = place + FIRST_COPY
                coverFiles[track.id]?.let { coverFiles[id] = it }
                track.copy(id = id, title = "${track.title} ${place / tracks.size}", addedAtMs = -place.toLong())
            }
        }
        boutIt = tracks.first().copy(
            id = BOUT_IT, title = "'Bout It", artist = "JMSN", album = "", albumId = -1, year = 0, durationMs = 204_000,
            format = AudioFormat("", 0, 0, 0, 2), hasCover = true,
        )
        coverFiles[BOUT_IT] = mock.resolve("bout-it.jpg")
    }

    private val byId = (all + boutIt).associateBy { it.id }

    override val state = MutableStateFlow(
        LibraryState(
            folders = listOf(DOWNLOADS, MUSIC),
            trackCount = all.size,
            favorites = setOf(1, 5, 16, 17, 8, 28, 27, BOUT_IT),
            isReady = true,
        ),
    )

    override val playlists = SamplePlaylists(this)
    override val servers = SampleServers { id -> state.update { it.copy(source = id, revision = it.revision + 1) } }

    /** A folder on a drive that is not there. */
    var unreachable: String? = null

    fun coverFile(trackId: Long): Path? = coverFiles[trackId]

    override fun addFolder(path: String) = state.update { it.copy(folders = it.folders + path) }
    override fun removeFolder(path: String) = state.update { it.copy(folders = it.folders - path) }
    override fun rescan() = Unit
    override suspend fun unreadableFolders() = emptySet<String>()

    override suspend fun tracks(query: String, sort: TrackSort, filter: TrackFilter): List<Track> {
        val words = query.lowercase().split(' ').filter { it.isNotEmpty() }
        val found = all.filter { track ->
            val isIn = when (filter) {
                TrackFilter.All -> true
                TrackFilter.Favorites -> track.id in state.value.favorites
                is TrackFilter.OfAlbum -> track.albumId == filter.albumId
                is TrackFilter.OfArtist -> track.artist == filter.name
                TrackFilter.Downloaded -> track.id in servers.files.value.downloaded
                is TrackFilter.InFolder -> isInFolder(track.path, filter.path)
            }
            isIn && words.all { it in track.title.lowercase() || it in track.artist.lowercase() || it in track.album.lowercase() }
        }
        val order: Comparator<Track> = when (sort.column) {
            TrackColumn.Title -> compareBy { it.title.lowercase() }
            TrackColumn.Artist -> compareBy { it.artist.lowercase() }
            TrackColumn.Album -> compareBy { it.album.lowercase() }
            TrackColumn.Year -> compareBy { it.year }
            TrackColumn.Duration -> compareBy { it.durationMs }
            TrackColumn.Added -> compareBy { it.addedAtMs }
            TrackColumn.TrackNumber -> compareBy { it.trackNumber }
        }
        return found.sortedWith(if (sort.descending) order.reversed() else order).ofSource()
    }

    private fun List<Track>.ofSource(): List<Track> {
        val source = state.value.source
        return if (source == 0L) this else map { it.copy(path = ServerPath.of(source, it.id.toString())) }
    }

    override suspend fun folder(path: String?): FolderContent {
        fun below(folder: String) = folder to all.filter { isInFolder(it.path, folder) }
        return if (path == null) FolderContent.ofRoots(state.value.folders.map(::below)) else FolderContent.of(path, below(path).second, isReachable = path != unreachable)
    }

    override suspend fun albums(query: String): List<Album> = all.groupBy { it.albumId }.map { (id, tracks) ->
        val first = tracks.first()
        Album(id, first.album, first.artist, first.year, tracks.size, tracks.sumOf { it.durationMs }, tracks.firstOrNull { it.hasCover }?.id)
    }.filter { query.lowercase() in it.title.lowercase() }

    override suspend fun artists(query: String): List<Artist> = all.groupBy { it.artist }.map { (name, tracks) ->
        Artist(name, tracks.size, tracks.distinctBy { it.albumId }.size, tracks.firstOrNull { it.hasCover }?.id)
    }.sortedBy { it.name }

    override suspend fun track(id: Long): Track? = byId[id]

    override suspend fun setFavorite(trackId: Long, favorite: Boolean) =
        state.update { it.copy(favorites = if (favorite) it.favorites + trackId else it.favorites - trackId) }

    override suspend fun lyrics(track: Track): Lyrics? = if (track.id == BOUT_IT) Lyrics(synced = BoutItLines) else null

    fun track(index: Int): Track = byId.getValue(index.toLong())

    companion object {
        const val BOUT_IT = 90L
        const val MUSIC = "/Users/me/Music"
        const val DOWNLOADS = "/Users/me/Downloads"
        private const val FIRST_COPY = 1000L

        /** As in the design, and the rest by artist in a second music folder. */
        private fun folderOf(place: Int, artist: String) = when {
            place < 10 -> MUSIC
            place < 30 -> "$MUSIC/${listOf("Ambient", "Hip hop", "Indie", "Soundtracks")[place / 5 - 2]}"
            else -> "$DOWNLOADS/$artist"
        }
        private val DesignOrder = listOf(
            1, 10, 4, 2, 5, 6, 16, 34, 0, 17, 14, 23, 8, 28, 21, 13, 22, 25, 24, 3, 30, 11, 18, 19, 32, 33, 29, 20, 7, 12,
        )
        private val BoutItLines = listOf(
            50 to "Say I'm 'bout it, you're 'bout it", 54 to "Say I'm 'bout it, you're 'bout it",
            58 to "I'm 'bout it, you're 'bout it", 62 to "People change if you just give them time",
            67 to "Everyone grows, there's some things you won't know until you die",
            74 to "Said, now I am gonna wait for you", 79 to "It's the right time to run away with you",
            84 to "You and I can talk about it every night", 89 to "But no one's gonna know unless you're doin' it right",
            95 to "'Cause it really doesn't matter if it's black or it's white",
            101 to "No one's gonna know unless you're doin' it right", 107 to "You and I can talk about it every night",
        ).map { (second, line) -> SyncedLine(second * 1000, line) }
    }
}

/** Covers from the files of the design, decoded on first use, with the seeds of `library.js`. */
class SampleCovers(private val library: SampleLibrary, mock: Path) : Covers {
    private val cache = HashMap<Pair<Path, Int>, ImageBitmap>()
    private val seeds: Map<String, Int> = Regex("'([^']+)': \\[\"#([0-9a-f]{6})\"").findAll(Files.readString(mock.resolve("library.js")))
        .associate { it.groupValues[1] to (it.groupValues[2].toInt(16) or 0xFF000000.toInt()) }

    override fun cached(trackId: Long, sizePx: Int): ImageBitmap? = library.coverFile(trackId)?.let { cache[it to sizePx] }

    override suspend fun load(trackId: Long, sizePx: Int): ImageBitmap? {
        val file = library.coverFile(trackId) ?: return null
        return cache.getOrPut(file to sizePx) { decode(file, sizePx) }
    }

    override fun release(image: ImageBitmap) = Unit
    override suspend fun isRoundCover(trackId: Long) = trackId == SampleLibrary.BOUT_IT

    override suspend fun backdrop(trackId: Long): ImageBitmap? = load(trackId, 32)

    override suspend fun seedColor(trackId: Long): Int? {
        val file = library.coverFile(trackId) ?: return null
        if (file.fileName.toString() == GREY_COVER) return null
        return seeds["covers/${file.fileName}"] ?: seeds[file.fileName.toString()]
    }

    private companion object {
        /** The black and white one. The real library finds that out from its pixels. */
        const val GREY_COVER = "01.jpg"
    }

    /** Scaled by the code of the app, so that the pictures show what it makes of a cover. */
    private fun decode(file: Path, sizePx: Int): ImageBitmap =
        checkNotNull(CoverImages.scaled(Files.readAllBytes(file), sizePx)) { file }.asComposeImageBitmap()
}
