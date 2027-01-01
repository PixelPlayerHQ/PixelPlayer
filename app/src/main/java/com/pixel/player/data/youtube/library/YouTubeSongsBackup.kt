package com.pixel.player.data.youtube.library

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.stream.JsonWriter
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.module.readObjects
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.YouTubeTrackDao
import com.pixel.player.data.database.toTrack
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.model.YouTubeAlbumRef
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubeTrack
import java.io.Reader
import java.io.Writer
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * The songs of YouTube Music in a backup. Its sections name them by ids that are the same on every
 * device, but unlike those of a server no sync brings the songs themselves back. They go along with
 * the sections that name them instead of being one the user can choose.
 */
class YouTubeSongsBackup @Inject constructor(
    private val musicDao: MusicDao,
    private val trackDao: YouTubeTrackDao,
    private val library: dagger.Lazy<YouTubeLibrary>
) {
    /** Whether any section can name a song of YouTube Music. */
    suspend fun hasSongs(): Boolean = withContext(Dispatchers.IO) { trackDao.count() > 0 }

    /**
     * Writes the songs in [songIds], the ones that the [sections] of a backup name, as a JSON array.
     * With all of [LIBRARY] in it the other saved songs go along, which no section names.
     */
    suspend fun write(songIds: Set<Long>, sections: Set<BackupSection>, out: Writer) = withContext(Dispatchers.IO) {
        val writtenIds = if (sections.containsAll(LIBRARY)) {
            songIds + musicDao.observeYouTubeSongIds().first()
        } else {
            songIds
        }
        val json = JsonWriter(out)
        json.beginArray()
        writtenIds.sorted().chunked(IDS_PER_QUERY).forEach { batch ->
            val savedIds = musicDao.getStoredSongIds(batch).toHashSet()
            trackDao.getTracks(batch).forEach { row ->
                json.jsonValue(row.toTrack().toJson(isSaved = row.songId in savedIds).toString())
            }
        }
        json.endArray()
        json.flush()
    }

    /**
     * Brings back the songs of [payload] that are in [songIds], the ones that the restored
     * [sections] name, and every saved one when all of [LIBRARY] was restored. Only adds: songs
     * saved since the backup stay. Songs go into the library when a section that puts them there
     * was restored, and take their likes from the favorites that are stored by now. [beforeSaving]
     * gets the ids of the ones the library doesn't have yet.
     */
    suspend fun restore(
        payload: Reader,
        songIds: Set<Long>,
        sections: Set<BackupSection>,
        beforeSaving: (newIds: List<String>) -> Unit
    ) = withContext(Dispatchers.IO) {
        val saved = ArrayList<YouTubeTrack>()
        val played = ArrayList<YouTubeTrack>()
        val withAllSaved = sections.containsAll(LIBRARY)
        readObjects(payload).forEach { entry ->
            val track = entry.toTrack() ?: return@forEach
            val isSaved = entry.boolean("saved")
            if (YouTubeIds.songId(track.videoId) !in songIds && !(isSaved && withAllSaved)) return@forEach
            if (isSaved) saved += track else played += track
        }
        library.get().rememberTracks(saved + played)
        if (saved.isEmpty() || sections.none { it in LIBRARY }) return@withContext
        val savedIds = saved.map { YouTubeIds.songId(it.videoId) }
        val storedIds = savedIds.chunked(IDS_PER_QUERY).flatMapTo(HashSet()) { musicDao.getStoredSongIds(it) }
        beforeSaving(savedIds.filter { it !in storedIds }.map(Long::toString))
        library.get().saveTracks(saved)
    }

    /** Takes the songs that a failed [restore] has put in the library out again. */
    suspend fun undoRestore(newIds: List<String>) = library.get().remove(newIds)

    /** A restored history replaces the old one, whose songs must not stay behind. Runs after [restore]. */
    suspend fun forgetReplacedHistory(sections: Set<BackupSection>) {
        if (BackupSection.PLAYBACK_HISTORY in sections || BackupSection.ENGAGEMENT_STATS in sections) {
            library.get().forgetUnreferenced()
        }
    }

    private fun YouTubeTrack.toJson(isSaved: Boolean) = JsonObject().apply {
        addProperty("videoId", videoId)
        addProperty("title", title)
        add("artists", JsonArray().apply {
            artists.forEach { artist ->
                add(JsonObject().apply {
                    addProperty("name", artist.name)
                    artist.browseId?.let { addProperty("browseId", it) }
                })
            }
        })
        album?.let {
            addProperty("album", it.title)
            addProperty("albumBrowseId", it.browseId)
            it.artist?.let { artist -> addProperty("albumArtist", artist) }
        }
        addProperty("durationMs", durationMs)
        thumbnailUrl?.let { addProperty("thumbnailUrl", it) }
        addProperty("isExplicit", isExplicit)
        addProperty("isVideo", isVideo)
        addProperty("trackNumber", trackNumber)
        addProperty("saved", isSaved)
    }

    /** Null for an entry that names no song, as only a damaged or hand-made backup has. */
    private fun JsonObject.toTrack(): YouTubeTrack? {
        val videoId = string("videoId")?.takeIf(YouTubeIds::isVideoId) ?: return null
        val album = string("album")
        val albumBrowseId = string("albumBrowseId")
        val artists: Iterable<JsonElement> = get("artists")?.takeIf { it.isJsonArray }?.asJsonArray ?: emptyList()
        return YouTubeTrack(
            videoId = videoId,
            title = string("title") ?: return null,
            artists = artists.filter { it.isJsonObject }.map { it.asJsonObject }.mapNotNull { artist ->
                artist.string("name")?.let { YouTubeArtistRef(it, artist.string("browseId")) }
            },
            album = if (album != null && albumBrowseId != null) {
                YouTubeAlbumRef(album, albumBrowseId, string("albumArtist"))
            } else {
                null
            },
            durationMs = string("durationMs")?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
            thumbnailUrl = string("thumbnailUrl"),
            isExplicit = boolean("isExplicit"),
            isVideo = boolean("isVideo"),
            trackNumber = string("trackNumber")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        )
    }

    private fun JsonObject.string(field: String): String? = get(field)?.takeIf { it.isJsonPrimitive }?.asString

    private fun JsonObject.boolean(field: String): Boolean = string(field) == "true"

    private companion object {
        /** Under SQLite's limit of 999 bound values. */
        const val IDS_PER_QUERY = 900

        /** Likes and playlists are made of songs in the library. */
        val LIBRARY = setOf(BackupSection.PLAYLISTS, BackupSection.FAVORITES)
    }
}
