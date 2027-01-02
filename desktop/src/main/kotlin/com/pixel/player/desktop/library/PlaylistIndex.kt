package com.pixel.player.desktop.library

import com.pixel.player.desktop.model.Track

/**
 * The SQL of playlists and plays. Like favorites they refer to `tracks.path`, which outlives the id
 * of a song: a file that comes back gets a new one. What is no longer in `tracks` stays here and is
 * left out of every answer.
 */
internal class PlaylistIndex(private val database: Database) {
    /** See [LibraryIndex.source]. */
    @Volatile
    var source: Long = 0

    /** Forgets what was deleted before the last end of the app, when nobody can take it back any more. */
    suspend fun cleanUp() = database.write {
        execute("DELETE FROM playlist_entries WHERE playlist_id IN (SELECT id FROM playlists WHERE is_deleted)")
        execute("DELETE FROM playlists WHERE is_deleted")
        execute("DELETE FROM lost_songs WHERE NOT ${isReferredTo("lost_songs.path")}")
    }

    suspend fun playlists(): List<Playlist> = database.read {
        val covers = HashMap<Long, MutableList<Long>>()
        query(COVERS, Playlist.MAX_COVERS) { covers.getOrPut(getLong(0)) { ArrayList(Playlist.MAX_COVERS) } += getLong(1) }
        query(
            """SELECT p.id, p.name, count(t.id), coalesce(sum(t.duration_ms), 0), count(e.id), p.remote_id IS NOT NULL
                FROM playlists p LEFT JOIN playlist_entries e ON e.playlist_id = p.id LEFT JOIN tracks t ON t.path = e.path
                WHERE NOT p.is_deleted AND p.source = ? GROUP BY p.id ORDER BY p.id""",
            source,
        ) {
            val id = getLong(0)
            val count = getInt(2)
            Playlist(id, getText(1), count, getLong(3), covers[id].orEmpty(), awayCount = getInt(4) - count, isFromServer = getBoolean(5))
        }
    }

    suspend fun create(name: String, tracks: List<Track>): Long = database.write {
        execute("INSERT INTO playlists(name, created_ms, source) VALUES (?, ?, ?)", name, System.currentTimeMillis(), source)
        val id = lastId()
        append(id, tracks.map { it.path })
        id
    }

    suspend fun rename(id: Long, name: String) = database.write { execute("UPDATE playlists SET name = ? WHERE id = ?", name, id) }

    suspend fun setDeleted(id: Long, isDeleted: Boolean) =
        database.write { execute("UPDATE playlists SET is_deleted = ? WHERE id = ?", isDeleted, id) }

    suspend fun entries(id: Long): List<PlaylistEntry> = database.read {
        val reader = TrackReader()
        query(
            """SELECT $TRACK_COLUMNS, entry FROM tracks
                JOIN (SELECT id AS entry, path AS entry_path, position FROM playlist_entries WHERE playlist_id = ?)
                ON path = entry_path ORDER BY position, entry""",
            id,
        ) { PlaylistEntry(getLong(TRACK_COLUMN_COUNT), reader.read(this)) }
    }

    /** All of a playlist in its order, also what is not in the library now. */
    suspend fun songs(id: Long): List<PlaylistFile.Song> = database.read {
        val reader = TrackReader()
        query(
            """SELECT $TRACK_COLUMNS, entry_path FROM
                (SELECT id AS entry, path AS entry_path, position FROM playlist_entries WHERE playlist_id = ?)
                LEFT JOIN tracks ON path = entry_path ORDER BY position, entry""",
            id,
        ) { PlaylistFile.Song(getText(TRACK_COLUMN_COUNT), if (isNull(0)) null else reader.read(this)) }
    }

    suspend fun add(id: Long, tracks: List<Track>, before: Long?, allowsCopies: Boolean): Int = database.write {
        val paths = tracks.map { it.path }
        val added = if (allowsCopies) {
            paths
        } else {
            val known = query("SELECT path FROM playlist_entries WHERE playlist_id = ?", id) { getText(0) }.toHashSet()
            paths.filter(known::add)
        }
        val entries = append(id, added)
        if (before != null) place(id, entries, before)
        added.size
    }

    suspend fun remove(id: Long, entries: Set<Long>): RemovedEntries = database.write {
        val rows = entries.mapNotNull { entry ->
            query("SELECT position, path FROM playlist_entries WHERE id = ? AND playlist_id = ?", entry, id) {
                RemovedEntries.Row(entry, getInt(0), getText(1))
            }.firstOrNull()
        }
        rows.forEach { execute("DELETE FROM playlist_entries WHERE id = ?", it.id) }
        RemovedEntries(id, rows)
    }

    suspend fun putBack(removed: RemovedEntries) = database.write {
        removed.rows.forEach {
            execute("INSERT INTO playlist_entries(id, playlist_id, position, path) VALUES (?, ?, ?, ?)", it.id, removed.playlistId, it.position, it.path)
        }
    }

    suspend fun move(id: Long, entries: Set<Long>, before: Long?) = database.write { place(id, entries, before) }

    /** Returns the new entries. */
    private fun Session.append(id: Long, paths: List<String>): Set<Long> {
        val end = query("SELECT coalesce(max(position), -1) + 1 FROM playlist_entries WHERE playlist_id = ?", id) { getInt(0) }.single()
        return paths.mapIndexedTo(LinkedHashSet()) { place, path ->
            execute("INSERT INTO playlist_entries(playlist_id, position, path) VALUES (?, ?, ?)", id, end + place, path)
            lastId()
        }
    }

    private fun Session.place(id: Long, entries: Set<Long>, before: Long?) {
        val old = query("SELECT id, position FROM playlist_entries WHERE playlist_id = ? ORDER BY position, id", id) { getLong(0) to getInt(1) }
        val (moved, others) = old.partition { it.first in entries }
        // In front of one that moves too means in front of the next that stays.
        val target = old.subList(old.indexOfFirst { it.first == before }.let { if (it < 0) old.size else it }, old.size)
            .firstOrNull { it.first !in entries }
        val at = if (target == null) others.size else others.indexOf(target)
        (others.subList(0, at) + moved + others.subList(at, others.size)).forEachIndexed { position, (entry, before) ->
            if (position != before) execute("UPDATE playlist_entries SET position = ? WHERE id = ?", position, entry)
        }
    }

    suspend fun addPlay(path: String, playedMs: Long) =
        database.write { execute("INSERT INTO plays(path, played_ms) VALUES (?, ?)", path, playedMs) }

    suspend fun tracks(list: SmartList, limit: Int): List<Track> {
        val order = when (list) {
            SmartList.RecentlyAdded -> "tracks WHERE source = ? ORDER BY added_ms DESC, $ALBUM_ORDER"
            SmartList.RecentlyPlayed -> "$PLAYED_TRACKS WHERE source = ? ORDER BY last_ms DESC, id"
            SmartList.MostPlayed -> "$PLAYED_TRACKS WHERE source = ? ORDER BY play_count DESC, last_ms DESC, id"
        }
        return database.read { query("SELECT $TRACK_COLUMNS FROM $order LIMIT ?", source, limit, row = TrackReader()::read) }
    }

    private fun Session.lastId(): Long = query("SELECT last_insert_rowid()") { getLong(0) }.single()

    internal companion object {
        private const val PLAYED_TRACKS =
            "(SELECT path AS played_path, count(*) AS play_count, max(played_ms) AS last_ms FROM plays GROUP BY path) JOIN tracks ON path = played_path"

        /** The first song with a cover of each album, numbered within its playlist. */
        private const val COVERS = """
            SELECT playlist_id, track_id FROM (
                SELECT playlist_id, track_id, row_number() OVER (PARTITION BY playlist_id ORDER BY first) AS place FROM (
                    SELECT e.playlist_id, t.id AS track_id, min(e.position) AS first
                    FROM playlist_entries e JOIN tracks t ON t.path = e.path
                    WHERE t.embedded_cover OR t.folder_cover IS NOT NULL
                    GROUP BY e.playlist_id, t.album_id
                )
            ) WHERE place <= ? ORDER BY playlist_id, place"""

        val SCHEMA = listOf(
            "CREATE TABLE playlists(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, created_ms INTEGER NOT NULL, " +
                "is_deleted INTEGER NOT NULL DEFAULT 0)",
            """CREATE TABLE playlist_entries(id INTEGER PRIMARY KEY AUTOINCREMENT, playlist_id INTEGER NOT NULL,
                position INTEGER NOT NULL, path TEXT NOT NULL)""",
            "CREATE INDEX playlist_entries_place ON playlist_entries(playlist_id, position)",
            "CREATE INDEX playlist_entries_path ON playlist_entries(path)",
            "CREATE TABLE plays(path TEXT NOT NULL, played_ms INTEGER NOT NULL)",
            "CREATE INDEX plays_path ON plays(path, played_ms)",
            // What is known of a song that is gone but in a playlist, a favorite or played, to know it again elsewhere.
            """CREATE TABLE lost_songs(path TEXT PRIMARY KEY, size INTEGER NOT NULL, modified_ns INTEGER NOT NULL,
                title_folded TEXT NOT NULL, artist_folded TEXT NOT NULL, duration_ms INTEGER NOT NULL) WITHOUT ROWID""",
            "CREATE INDEX lost_songs_duration ON lost_songs(duration_ms)",
        )
    }
}

private fun isReferredTo(path: String) = listOf("favorites", "playlist_entries", "plays")
    .joinToString(" OR ", "(", ")") { "$path IN (SELECT path FROM $it)" }

/**
 * Call it before the song at [path] leaves `tracks`. What refers to it goes on with a copy of it that
 * is there already, as after a move to another drive, else waits for it in `lost_songs`.
 */
internal fun Session.letGo(path: String) {
    val copy = query(
        """SELECT other.path FROM tracks t JOIN tracks other ON other.duration_ms = t.duration_ms AND other.title_folded = t.title_folded
            AND other.artist_folded = t.artist_folded AND other.path <> t.path AND other.source = t.source
            WHERE t.path = ? AND ${isReferredTo("t.path")} ORDER BY other.path LIMIT 1""",
        path,
    ) { getText(0) }.firstOrNull()
    if (copy != null) return changeReferences(path, copy)
    execute(
        """INSERT OR REPLACE INTO lost_songs(path, size, modified_ns, title_folded, artist_folded, duration_ms)
            SELECT path, size, modified_ns, title_folded, artist_folded, duration_ms
            FROM tracks WHERE path = ? AND ${isReferredTo("tracks.path")}""",
        path,
    )
}

/**
 * For a new song in `tracks`: if it is one that was lost, its favorite, places and plays are its own
 * again. That is the same path, else the same file or one with the same title, artist and length elsewhere. Not the
 * same album: without a tag, that is the name of the folder.
 */
internal fun Session.recover(path: String) {
    val lost = query(
        """SELECT l.path FROM tracks t JOIN lost_songs l ON l.duration_ms = t.duration_ms
            WHERE t.path = ?1 AND (l.size = t.size AND l.modified_ns = t.modified_ns OR
                l.title_folded = t.title_folded AND l.artist_folded = t.artist_folded)
            AND NOT EXISTS (SELECT 1 FROM lost_songs WHERE path = ?1)
            ORDER BY l.size = t.size AND l.modified_ns = t.modified_ns DESC, l.path LIMIT 1""",
        path,
    ) { getText(0) }.firstOrNull()
    if (lost != null) changeReferences(lost, path)
    execute("DELETE FROM lost_songs WHERE path = ? OR path = ?", path, lost)
}

/** Everything that refers to the song at [from] now refers to the one at [to]. */
internal fun Session.changeReferences(from: String, to: String) {
    execute("UPDATE OR REPLACE favorites SET path = ? WHERE path = ?", to, from)
    execute(
        """UPDATE playlist_entries SET path = ?1 WHERE path = ?2
            AND NOT EXISTS (SELECT 1 FROM playlist_entries same WHERE same.playlist_id = playlist_entries.playlist_id AND same.path = ?1)""",
        to, from,
    )
    execute("UPDATE plays SET path = ? WHERE path = ?", to, from)
}
