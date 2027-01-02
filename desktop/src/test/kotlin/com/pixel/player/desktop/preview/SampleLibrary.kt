package com.pixel.player.desktop.preview

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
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
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

/**
 * Made-up songs in the order, with the favorites and the lyrics that the design shows. The pictures of
 * the design have the songs of its [mock] instead, which is only on the machine of the designer.
 */
class SampleLibrary(mock: Path? = null, copies: Int = 1) : Library {
    private val sources: List<JsonObject> = Json.parseToJsonElement(
        if (mock != null) Files.readString(mock.resolve("tracks.json")) else checkNotNull(javaClass.getResource("/sample-tracks.json")).readText(),
    ).jsonArray.map { it.jsonObject }

    private val order = DesignOrder + sources.indices.filter { it !in DesignOrder }
    private val coverNames = HashMap<Long, String>()

    /** Ids are the places in `sample-tracks.json`, which match those in `mock.js`. */
    val all: List<Track>
    val wayOut: Track

    init {
        val albumIds = HashMap<String, Long>()
        fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
        for (index in order) {
            val source = sources[index]
            albumIds.getOrPut(source.text("artist") + "\u0000" + source.text("album")) { index.toLong() }
            val cover = source.text("cover")
            if (cover.isNotEmpty()) {
                coverNames[index.toLong()] = cover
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
                hasCover = index.toLong() in coverNames,
            )
        }
        all = if (copies == 1) {
            tracks
        } else {
            List(tracks.size * copies) { place ->
                val track = tracks[place % tracks.size]
                if (place < tracks.size) return@List track
                val id = place + FIRST_COPY
                coverNames[track.id]?.let { coverNames[id] = it }
                track.copy(id = id, title = "${track.title} ${place / tracks.size}", addedAtMs = -place.toLong())
            }
        }
        wayOut = tracks.first().copy(
            id = WAY_OUT, title = "'Way Out", artist = "JMRL", album = "", albumId = -1, year = 0, durationMs = 204_000,
            format = AudioFormat("", 0, 0, 0, 2), hasCover = true,
        )
        coverNames[WAY_OUT] = "bout-it.jpg"
    }

    private val byId = (all + wayOut).associateBy { it.id }

    override val state = MutableStateFlow(
        LibraryState(
            folders = listOf(DOWNLOADS, MUSIC),
            trackCount = all.size,
            favorites = setOf(1, 5, 16, 17, 8, 28, 27, WAY_OUT),
            isReady = true,
        ),
    )

    override val playlists = SamplePlaylists(this)
    override val servers = SampleServers { id -> state.update { it.copy(source = id, revision = it.revision + 1) } }

    /** A folder on a drive that is not there. */
    var unreachable: String? = null

    fun coverName(trackId: Long): String? = coverNames[trackId]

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

    override suspend fun lyrics(track: Track): Lyrics? = if (track.id == WAY_OUT) Lyrics(synced = WayOutLines) else null

    fun track(index: Int): Track = byId.getValue(index.toLong())

    companion object {
        const val WAY_OUT = 90L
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
        private val WayOutLines = listOf(
            50 to "Say I'm out here, you're out here", 54 to "Say I'm out here, you're out here",
            58 to "I'm out here, you're out here", 62 to "Rivers widen if you just give them rains",
            67 to "Every road bends, there's some corner you won't see till the end",
            74 to "Well, now I am going to look back", 79 to "It's the right hour to row away at dawn.",
            84 to "You and I can walk the harbor every day", 89 to "But no one's ever going to see unless you hold a light",
            95 to "'Cause it hardly ever matters if it's noon or it's night",
            101 to "No one's going to see unless you hold up a light", 107 to "You and I can walk the harbor every day",
        ).map { (second, line) -> SyncedLine(second * 1000, line) }
    }
}

/** Covers from the files of the design with the seeds of `library.js`, or made up like the songs. Decoded on first use. */
class SampleCovers(private val library: SampleLibrary, private val mock: Path? = null) : Covers {
    private val cache = HashMap<Pair<String, Int>, ImageBitmap>()
    private val seeds: Map<String, Int> = mock?.let { folder ->
        Regex("'([^']+)': \\[\"#([0-9a-f]{6})\"").findAll(Files.readString(folder.resolve("library.js")))
            .associate { it.groupValues[1] to (it.groupValues[2].toInt(16) or OPAQUE) }
    }.orEmpty()

    override fun cached(trackId: Long, sizePx: Int): ImageBitmap? = library.coverName(trackId)?.let { cache[it to sizePx] }

    override suspend fun load(trackId: Long, sizePx: Int): ImageBitmap? {
        val name = library.coverName(trackId) ?: return null
        return cache.getOrPut(name to sizePx) {
            // Scaled by the code of the app, so that the pictures show what it makes of a cover.
            checkNotNull(CoverImages.scaled(mock?.let { Files.readAllBytes(it.resolve(name)) } ?: madeUpCover(name), sizePx)) { name }.asComposeImageBitmap()
        }
    }

    override fun release(image: ImageBitmap) = Unit
    override suspend fun isRoundCover(trackId: Long) = trackId == SampleLibrary.WAY_OUT

    override suspend fun backdrop(trackId: Long): ImageBitmap? = load(trackId, 32)

    /** None for the grey one, which the real library finds out from its pixels. */
    override suspend fun seedColor(trackId: Long): Int? {
        val name = library.coverName(trackId) ?: return null
        if (mock == null) return madeUpColor(name)
        return if (name == "covers/01.jpg") null else seeds[name]
    }
}

private const val OPAQUE = 0xFF shl 24

/** What the cover called [name] is made of: a hue of its own, very light and very dark ones among them. Null is grey. */
private fun madeUpColor(name: String): Int? {
    val number = name.toIntOrNull() ?: return 0xFF75A6C6.toInt()
    if (number == 1) return null
    val (saturation, brightness) = when {
        number % 9 == 0 -> 0.06f to 0.98f
        number % 9 == 4 -> 0.5f to 0.07f
        else -> 0.45f + number % 4 * 0.12f to 0.75f
    }
    return Color.hsv(number * 47f % 360f, saturation, brightness).toArgb()
}

/** A slanted gradient with a disc on it, as a PNG. One is wider than it is high. */
private fun madeUpCover(name: String): ByteArray {
    val color = Color(madeUpColor(name) ?: 0xFF202020.toInt())
    val number = name.toIntOrNull() ?: 0
    val height = 400
    val width = if (number == 12) height * 3 / 2 else height
    val picture = ImageBitmap(width, height)
    val size = Size(width.toFloat(), height.toFloat())
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(picture), size) {
        drawRect(Brush.linearGradient(listOf(lerp(color, Color.White, 0.35f), color, lerp(color, Color.Black, 0.35f)), Offset.Zero, Offset(size.width, size.height)))
        drawCircle(lerp(color, if (number % 2 == 0) Color.White else Color.Black, 0.25f), height * 0.27f, Offset(width * (0.3f + number % 5 * 0.1f), height * 0.45f))
    }
    return checkNotNull(Image.makeFromBitmap(picture.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)).bytes
}
