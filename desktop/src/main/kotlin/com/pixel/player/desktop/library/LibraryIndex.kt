package com.pixel.player.desktop.library

import androidx.sqlite.SQLiteStatement
import com.pixel.player.desktop.engine.ProbeResult
import com.pixel.player.desktop.model.Album
import com.pixel.player.desktop.model.Artist
import com.pixel.player.desktop.model.AudioFormat
import com.pixel.player.desktop.model.Track
import com.pixel.player.utils.artistNameKey
import com.pixel.player.utils.foldText
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A file as the index knows it. [id] is null for one that holds no music. */
internal class KnownFile(
    val id: Long?,
    val path: String,
    val size: Long,
    val modifiedNs: Long,
    val durationMs: Long,
    val coverStamp: Long,
)

internal sealed interface ScanChange {
    /** A song that is new, or takes the place of [id]. [addedMs] only counts for a new one. */
    class Song(
        val id: Long?,
        val file: FoundFile,
        val probe: ProbeResult,
        val tags: TrackTags,
        val addedMs: Long,
        val server: OnServer? = null,
    ) : ScanChange

    /** [folderPath] is where the song is in the folders of the server, [coverKey] tells its cover from others without loading it. */
    class OnServer(val id: Long, val folderPath: String, val coverKey: Long?)
    /** A file without music in it, which is not read again until it changes. */
    class NoMusic(val file: FoundFile) : ScanChange
    class FolderCover(val id: Long, val file: FoundFile) : ScanChange
    class Gone(val path: String) : ScanChange
}

internal class MusicFolder(val path: String, val isScanned: Boolean)

/** Where a track's cover comes from. [key] is null until the cover was read once. */
internal class CoverSource(
    val path: String,
    val isEmbedded: Boolean,
    val folderCover: String?,
    val key: Long?,
    val modifiedNs: Long,
    val folderCoverStamp: Long,
)

/**
 * The SQL of the library. Everything but the folders, the favorites, the ids, [playlists] and
 * [servers] can be read again from the files.
 */
internal class LibraryIndex(file: Path) : AutoCloseable {
    private val database = Database(file, VERSIONS)
    val playlists = PlaylistIndex(database)
    val servers = ServerIndex(database)

    /** The server whose songs, albums, artists and playlists the answers hold, or 0 for those of this computer. */
    @Volatile
    var source: Long = 0
        set(value) {
            field = value
            playlists.source = value
        }

    override fun close() = database.close()

    // Folders and favorites

    suspend fun folders(): List<MusicFolder> = database.read {
        query("SELECT path, scanned FROM folders ORDER BY path") { MusicFolder(getText(0), getBoolean(1)) }
    }

    suspend fun addFolder(path: String) =
        database.write { execute("INSERT OR IGNORE INTO folders(path, scanned) VALUES (?, 0)", path) }

    suspend fun removeFolder(path: String) = database.write { execute("DELETE FROM folders WHERE path = ?", path) }

    suspend fun setScanned(folders: List<String>) = database.write {
        folders.forEach { execute("UPDATE folders SET scanned = 1 WHERE path = ?", it) }
    }

    suspend fun favorites(): Set<Long> = database.read {
        query("SELECT id FROM tracks WHERE path IN (SELECT path FROM favorites)") { getLong(0) }.toHashSet()
    }

    suspend fun setFavorite(trackId: Long, favorite: Boolean) = database.write {
        if (favorite) {
            execute("INSERT OR IGNORE INTO favorites(path) SELECT path FROM tracks WHERE id = ?", trackId)
        } else {
            execute("DELETE FROM favorites WHERE path = (SELECT path FROM tracks WHERE id = ?)", trackId)
        }
    }

    // Scanning

    suspend fun knownFiles(): List<KnownFile> = database.read {
        query("SELECT id, path, size, modified_ns, duration_ms, folder_cover_stamp FROM tracks WHERE source = 0") {
            KnownFile(getLong(0), getText(1), getLong(2), getLong(3), getLong(4), getLong(5))
        } + query("SELECT path, size, modified_ns FROM no_music") {
            KnownFile(id = null, getText(0), getLong(1), getLong(2), durationMs = 0, coverStamp = 0)
        }
    }

    suspend fun forgetNoMusic() = database.write { execute("DELETE FROM no_music") }

    suspend fun apply(changes: List<ScanChange>) = database.write {
        for (change in changes) {
            when (change) {
                is ScanChange.Song -> save(change)
                is ScanChange.NoMusic -> {
                    delete(change.file.path)
                    execute(
                        "INSERT INTO no_music(path, size, modified_ns) VALUES (?, ?, ?)",
                        change.file.path, change.file.size, change.file.modifiedNs,
                    )
                }
                is ScanChange.FolderCover -> execute(
                    """UPDATE tracks SET folder_cover = ?, folder_cover_stamp = ?,
                        cover_key = CASE WHEN embedded_cover THEN cover_key END WHERE id = ?""",
                    change.file.coverPath, change.file.coverStamp, change.id,
                )
                is ScanChange.Gone -> delete(change.path)
            }
        }
    }

    private fun Session.delete(path: String) {
        letGo(path)
        execute("DELETE FROM credits WHERE track_id = (SELECT id FROM tracks WHERE path = ?)", path)
        execute("DELETE FROM tracks WHERE path = ?", path)
        execute("DELETE FROM no_music WHERE path = ?", path)
    }

    private fun Session.save(song: ScanChange.Song) {
        val (file, tags) = song.file to song.tags
        val format = song.probe.format
        val values = arrayOf<Any?>(
            file.path, file.size, file.modifiedNs,
            tags.title, tags.artist, tags.album, tags.albumArtist, tags.albumId,
            tags.trackNumber, tags.discNumber, tags.year, tags.genre, song.probe.durationMs,
            format.codec, format.sampleRate, format.bitDepth, format.bitrateKbps, format.channels,
            tags.gainTrackDb, tags.gainAlbumDb,
            song.probe.hasCover, file.coverPath, file.coverStamp, song.server?.coverKey,
            foldText(tags.title), foldText(tags.artist), foldText(tags.album), foldText(tags.albumArtist),
            foldText("${tags.title}\n${tags.artist}\n${tags.album}\n${tags.genre}"),
            song.server?.id ?: 0, song.server?.folderPath.orEmpty(),
        )
        execute("DELETE FROM no_music WHERE path = ?", file.path)
        val id = if (song.id == null) {
            execute(INSERT_TRACK, *values, song.addedMs)
            query("SELECT last_insert_rowid()") { getLong(0) }.single().also { if (song.server == null) recover(file.path) }
        } else {
            val before = query("SELECT path FROM tracks WHERE id = ?", song.id) { getText(0) }.single()
            if (before != file.path) changeReferences(before, file.path)
            execute(UPDATE_TRACK, *values, song.id)
            execute("DELETE FROM credits WHERE track_id = ?", song.id)
            song.id
        }
        for (name in tags.artists) {
            val key = artistNameKey(name)
            execute("INSERT OR IGNORE INTO artists(key, name, sort) VALUES (?, ?, ?)", key, name, foldText(name))
            execute("INSERT OR IGNORE INTO credits(artist_key, track_id) VALUES (?, ?)", key, id)
        }
    }

    // Covers

    suspend fun coverSource(trackId: Long): CoverSource? = database.read {
        query("SELECT path, embedded_cover, folder_cover, cover_key, modified_ns, folder_cover_stamp FROM tracks WHERE id = ?", trackId) {
            CoverSource(
                getText(0), getBoolean(1), textOrNull(2), if (isNull(3)) null else getLong(3), getLong(4), getLong(5),
            )
        }.firstOrNull()
    }

    /** False, and without effect, when a scan found another cover than [source] in the meantime. */
    suspend fun setCoverKey(trackId: Long, source: CoverSource, key: Long): Boolean = database.write {
        execute(
            "UPDATE tracks SET cover_key = ? WHERE id = ? AND modified_ns = ? AND folder_cover_stamp = ?",
            key, trackId, source.modifiedNs, source.folderCoverStamp,
        )
        query("SELECT changes()") { getLong(0) }.single() > 0
    }

    suspend fun coverKeys(): Set<Long> = database.read {
        query("SELECT DISTINCT cover_key FROM tracks WHERE cover_key IS NOT NULL") { getLong(0) }.toHashSet()
    }

    /** Null when this cover was not looked at yet. */
    suspend fun coverLook(coverKey: Long): CoverLook? = database.read {
        query("SELECT seed_color, is_round FROM cover_looks WHERE cover_key = ?", coverKey) {
            CoverLook(if (isNull(0)) null else getInt(0), getBoolean(1))
        }.firstOrNull()
    }

    suspend fun setCoverLook(coverKey: Long, look: CoverLook) = database.write {
        execute(
            "INSERT OR REPLACE INTO cover_looks(cover_key, seed_color, is_round) VALUES (?, ?, ?)",
            coverKey, look.seedColor, look.isRound,
        )
    }

    suspend fun forgetUnusedCoverLooks() = database.write {
        execute("DELETE FROM cover_looks WHERE cover_key NOT IN (SELECT cover_key FROM tracks WHERE cover_key IS NOT NULL)")
    }

    // Reading

    suspend fun trackCount(): Int = database.read { query("SELECT count(*) FROM tracks WHERE source = ?", source) { getInt(0) }.single() }

    suspend fun track(id: Long): Track? =
        database.read { query("SELECT $TRACK_COLUMNS FROM tracks WHERE id = ?", id, row = TrackReader()::read).firstOrNull() }

    suspend fun tracks(query: String, sort: TrackSort, filter: TrackFilter): List<Track> {
        val words = searchWords(query)
        val (condition, arguments) = when (filter) {
            TrackFilter.All -> "1" to emptyList<Any>()
            TrackFilter.Favorites -> "path IN (SELECT path FROM favorites)" to emptyList()
            is TrackFilter.OfAlbum -> "album_id = ?" to listOf(filter.albumId)
            is TrackFilter.OfArtist ->
                "id IN (SELECT track_id FROM credits WHERE artist_key = ?)" to listOf(artistNameKey(filter.name))
            // 0 comes right after / in every order of characters.
            is TrackFilter.InFolder -> (if (source == 0L) "path > ? AND path < ?" else "folder_path > ? AND folder_path < ?") to
                filter.path.trimEnd('/').let { listOf("$it/", "${it}0") }
            TrackFilter.Downloaded -> "path IN (SELECT path FROM song_files WHERE is_download AND name IS NOT NULL)" to emptyList()
        }
        val sql = "SELECT $TRACK_COLUMNS FROM tracks WHERE source = ? AND $condition${allWordsIn("search", words)} ORDER BY ${orderBy(sort)}"
        val args = (listOf<Any>(source) + arguments + words).toTypedArray()
        return database.read { query(sql, *args, row = TrackReader()::read) }
    }

    /** What is in [path] of the folders of the server, which are those in the paths of its songs. */
    suspend fun serverFolder(path: String): FolderContent {
        val places = HashMap<Long, String>()
        val start = path.trimEnd('/')
        val tracks = database.read {
            val reader = TrackReader()
            query("SELECT $TRACK_COLUMNS, folder_path FROM tracks WHERE source = ? AND folder_path > ? AND folder_path < ?", source, "$start/", "${start}0") {
                reader.read(this).also { places[it.id] = getText(TRACK_COLUMN_COUNT) }
            }
        }
        return withContext(Dispatchers.Default) { FolderContent.of(start, tracks) { places.getValue(it.id) } }
    }

    suspend fun albums(query: String): List<Album> {
        val words = searchWords(query)
        val hasOneArtist = "count(DISTINCT album_artist_folded) = 1"
        val sql = """
            SELECT album_id, min(album), CASE WHEN $hasOneArtist THEN min(album_artist) ELSE '$VARIOUS_ARTISTS' END,
                max(year), count(*), sum(duration_ms),
                (SELECT c.id FROM tracks c WHERE c.album_id = t.album_id AND (c.embedded_cover OR c.folder_cover IS NOT NULL)
                    ORDER BY c.disc_number, c.track_number LIMIT 1)
            FROM tracks t WHERE source = ? GROUP BY album_id
            HAVING 1${allWordsIn("min(album_folded) || ' ' || group_concat(DISTINCT album_artist_folded)", words)}
            ORDER BY min(album_folded),
                CASE WHEN $hasOneArtist THEN min(album_artist_folded) ELSE '${foldText(VARIOUS_ARTISTS)}' END, album_id"""
        return database.read {
            query(sql, source, *words.toTypedArray()) {
                Album(
                    id = getLong(0),
                    title = getText(1),
                    artist = getText(2),
                    year = getInt(3),
                    trackCount = getInt(4),
                    durationMs = getLong(5),
                    coverTrackId = if (isNull(6)) null else getLong(6),
                )
            }
        }
    }

    suspend fun artists(query: String): List<Artist> {
        val words = searchWords(query)
        val sql = """
            SELECT a.name, count(*), count(DISTINCT t.album_id),
                min(CASE WHEN t.embedded_cover OR t.folder_cover IS NOT NULL THEN t.id END)
            FROM artists a JOIN credits c ON c.artist_key = a.key JOIN tracks t ON t.id = c.track_id
            WHERE t.source = ?${allWordsIn("a.sort", words)} GROUP BY a.key ORDER BY a.sort, a.key"""
        return database.read {
            query(sql, source, *words.toTypedArray()) {
                Artist(getText(0), getInt(1), getInt(2), if (isNull(3)) null else getLong(3))
            }
        }
    }

    private fun searchWords(query: String): List<String> = foldText(query).split(WHITESPACE).filter { it.isNotEmpty() }

    private fun allWordsIn(text: String, words: List<String>): String = " AND instr($text, ?) > 0".repeat(words.size)

    /** Songs with the same value stay in album order, also when that value is sorted downwards. */
    private fun orderBy(sort: TrackSort): String {
        val direction = if (sort.descending) " DESC" else ""
        return when (sort.column) {
            TrackColumn.Title -> "title_folded$direction, artist_folded, id"
            TrackColumn.Artist -> "artist_folded$direction, $ALBUM_ORDER"
            TrackColumn.Album -> "album_folded$direction, album_id, disc_number, track_number, title_folded"
            TrackColumn.Year -> "year$direction, $ALBUM_ORDER"
            TrackColumn.Duration -> "duration_ms$direction, title_folded, id"
            TrackColumn.Added -> "added_ms$direction, $ALBUM_ORDER"
            TrackColumn.TrackNumber -> "disc_number$direction, track_number$direction, title_folded, id"
        }
    }

    companion object {
        private const val VARIOUS_ARTISTS = "Various Artists"
        private val WHITESPACE = Regex("""\s+""")

        /** In the order of the values in [save]. */
        private val SCANNED_COLUMNS = listOf(
            "path", "size", "modified_ns",
            "title", "artist", "album", "album_artist", "album_id",
            "track_number", "disc_number", "year", "genre", "duration_ms",
            "codec", "sample_rate", "bit_depth", "bitrate_kbps", "channels",
            "gain_track_db", "gain_album_db",
            "embedded_cover", "folder_cover", "folder_cover_stamp", "cover_key",
            "title_folded", "artist_folded", "album_folded", "album_artist_folded", "search",
            "source", "folder_path",
        )
        private val INSERT_TRACK = "INSERT INTO tracks(${SCANNED_COLUMNS.joinToString()}, added_ms) " +
            "VALUES (${SCANNED_COLUMNS.joinToString { "?" }}, ?)"
        private val UPDATE_TRACK = "UPDATE tracks SET ${SCANNED_COLUMNS.joinToString { "$it = ?" }} WHERE id = ?"

        private val SCHEMA = listOf(
            "CREATE TABLE folders(path TEXT PRIMARY KEY, scanned INTEGER NOT NULL) WITHOUT ROWID",
            // By path and not by id, so that a favorite is still one when its file comes back.
            "CREATE TABLE favorites(path TEXT PRIMARY KEY) WITHOUT ROWID",
            "CREATE TABLE no_music(path TEXT PRIMARY KEY, size INTEGER NOT NULL, modified_ns INTEGER NOT NULL) WITHOUT ROWID",
            // AUTOINCREMENT: the id of a removed song never becomes that of another one.
            """CREATE TABLE tracks(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                path TEXT NOT NULL UNIQUE,
                size INTEGER NOT NULL,
                modified_ns INTEGER NOT NULL,
                added_ms INTEGER NOT NULL,
                title TEXT NOT NULL,
                artist TEXT NOT NULL,
                album TEXT NOT NULL,
                album_artist TEXT NOT NULL,
                album_id INTEGER NOT NULL,
                track_number INTEGER NOT NULL,
                disc_number INTEGER NOT NULL,
                year INTEGER NOT NULL,
                genre TEXT NOT NULL,
                duration_ms INTEGER NOT NULL,
                codec TEXT NOT NULL,
                sample_rate INTEGER NOT NULL,
                bit_depth INTEGER NOT NULL,
                bitrate_kbps INTEGER NOT NULL,
                channels INTEGER NOT NULL,
                gain_track_db REAL,
                gain_album_db REAL,
                embedded_cover INTEGER NOT NULL,
                folder_cover TEXT,
                folder_cover_stamp INTEGER NOT NULL,
                cover_key INTEGER,
                title_folded TEXT NOT NULL,
                artist_folded TEXT NOT NULL,
                album_folded TEXT NOT NULL,
                album_artist_folded TEXT NOT NULL,
                search TEXT NOT NULL
            )""",
            "CREATE INDEX tracks_title ON tracks(title_folded, artist_folded)",
            "CREATE INDEX tracks_artist ON tracks(artist_folded, $ALBUM_ORDER)",
            "CREATE INDEX tracks_album ON tracks(album_folded, album_id, disc_number, track_number, title_folded)",
            "CREATE INDEX tracks_album_id ON tracks(album_id, disc_number, track_number)",
            "CREATE INDEX tracks_year ON tracks(year, $ALBUM_ORDER)",
            "CREATE INDEX tracks_duration ON tracks(duration_ms, title_folded)",
            "CREATE INDEX tracks_added ON tracks(added_ms, $ALBUM_ORDER)",
            "CREATE TABLE artists(key TEXT PRIMARY KEY, name TEXT NOT NULL, sort TEXT NOT NULL) WITHOUT ROWID",
            """CREATE TABLE credits(artist_key TEXT NOT NULL, track_id INTEGER NOT NULL,
                PRIMARY KEY(artist_key, track_id)) WITHOUT ROWID""",
            "CREATE INDEX credits_track ON credits(track_id)",
            "CREATE TABLE cover_looks(cover_key INTEGER PRIMARY KEY, seed_color INTEGER, is_round INTEGER NOT NULL)",
        )

        /** Only ever add to the end: what is here has run in the databases that people have. */
        val VERSIONS = listOf(SCHEMA, PlaylistIndex.SCHEMA, ServerIndex.SCHEMA)
    }
}

internal const val ALBUM_ORDER = "album_folded, album_id, disc_number, track_number, title_folded"

/** What [TrackReader] reads. */
internal const val TRACK_COLUMNS = """id, path, title, artist, album, album_artist, album_id, track_number, disc_number,
    year, genre, duration_ms, codec, sample_rate, bit_depth, bitrate_kbps, channels, gain_track_db, gain_album_db,
    added_ms, embedded_cover OR folder_cover IS NOT NULL"""
internal const val TRACK_COLUMN_COUNT = 21

/** Reads [TRACK_COLUMNS]. Equal names of one result share a string, which halves a big library's memory. */
internal class TrackReader {
    private val strings = HashMap<String, String>()

    private fun shared(text: String): String = strings.getOrPut(text) { text }

    fun read(row: SQLiteStatement): Track = with(row) {
        Track(
            id = getLong(0),
            path = getText(1),
            title = getText(2),
            artist = shared(getText(3)),
            album = shared(getText(4)),
            albumArtist = shared(getText(5)),
            albumId = getLong(6),
            trackNumber = getInt(7),
            discNumber = getInt(8),
            year = getInt(9),
            genre = shared(getText(10)),
            durationMs = getLong(11),
            format = AudioFormat(shared(getText(12)), getInt(13), getInt(14), getInt(15), getInt(16)),
            replayGainTrackDb = if (isNull(17)) null else getFloat(17),
            replayGainAlbumDb = if (isNull(18)) null else getFloat(18),
            addedAtMs = getLong(19),
            hasCover = getBoolean(20),
        )
    }
}

private fun SQLiteStatement.textOrNull(index: Int): String? = if (isNull(index)) null else getText(index)
