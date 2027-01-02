package com.pixel.player.desktop.library

import com.pixel.player.desktop.server.Server
import com.pixel.player.desktop.server.ServerDetails
import com.pixel.player.desktop.server.ServerKind
import com.pixel.player.desktop.server.ServerPath
import kotlinx.serialization.json.Json

/** [mark] is what the last complete pass over its songs returned. [isOffline] by the choice of a person. */
internal class StoredServer(val server: Server, val mark: String?, val syncedMs: Long, val isOffline: Boolean, val songCount: Int)

internal class KnownSong(val id: Long, val stamp: Long, val size: Long)

/** Something that a server has not heard yet. */
internal class Message(val id: Long, val kind: Kind, val songId: String, val value: Long) {
    /** The value is 1 for a favorite and 0 for one no more, or when the song was played. */
    enum class Kind { Favorite, Play }
}

/** A song of a server that is on this computer, or is meant to be: then it has no [name] yet. */
internal class StoredSong(val path: String, val trackId: Long?, val name: String?, val size: Long, val isDownload: Boolean, val usedMs: Long)

/** The SQL of servers and of what is kept of them, except for the songs, which are in `tracks` with the others. */
internal class ServerIndex(private val database: Database) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun servers(): List<StoredServer> = database.read {
        query(
            """SELECT id, kind, name, url, user_name, account, details, mark, synced_ms, is_offline,
                (SELECT count(*) FROM tracks WHERE source = servers.id) FROM servers ORDER BY id""",
        ) {
            val server = Server(
                getLong(0), ServerKind.valueOf(getText(1)), getText(2), getText(3), getText(4), getText(5),
                json.decodeFromString(ServerDetails.serializer(), getText(6)),
            )
            StoredServer(server, if (isNull(7)) null else getText(7), getLong(8), getBoolean(9), getInt(10))
        }
    }

    suspend fun add(server: Server): Long = database.write {
        execute(
            "INSERT INTO servers(kind, name, url, user_name, account, details) VALUES (?, ?, ?, ?, ?, ?)",
            server.kind.name, server.name, server.url, server.userName, server.account, encode(server.details),
        )
        query("SELECT last_insert_rowid()") { getLong(0) }.single()
    }

    suspend fun update(server: Server) = database.write {
        execute(
            "UPDATE servers SET name = ?, url = ?, user_name = ?, details = ? WHERE id = ?",
            server.name, server.url, server.userName, encode(server.details), server.id,
        )
    }

    private fun encode(details: ServerDetails) = json.encodeToString(ServerDetails.serializer(), details)

    /** The server that was shown last, 0 for this computer. */
    suspend fun shown(): Long = database.read { query("SELECT id FROM servers WHERE is_shown") { getLong(0) }.firstOrNull() ?: 0 }

    suspend fun setShown(id: Long) = database.write { execute("UPDATE servers SET is_shown = (id = ?)", id) }

    suspend fun setSynced(id: Long, mark: String?, atMs: Long) =
        database.write { execute("UPDATE servers SET mark = ?, synced_ms = ? WHERE id = ?", mark, atMs, id) }

    suspend fun setOffline(id: Long, isOffline: Boolean) =
        database.write { execute("UPDATE servers SET is_offline = ? WHERE id = ?", isOffline, id) }

    /** With everything that is known from it. Files are for the caller to delete. */
    suspend fun remove(id: Long) = database.write {
        val (start, end) = pathsOf(id)
        execute("DELETE FROM credits WHERE track_id IN (SELECT id FROM tracks WHERE source = ?)", id)
        execute("DELETE FROM tracks WHERE source = ?", id)
        execute("DELETE FROM playlist_entries WHERE playlist_id IN (SELECT id FROM playlists WHERE source = ?)", id)
        execute("DELETE FROM playlists WHERE source = ?", id)
        for (table in listOf("favorites", "plays", "song_files")) execute("DELETE FROM $table WHERE path > ? AND path < ?", start, end)
        execute("DELETE FROM server_messages WHERE source = ?", id)
        execute("DELETE FROM servers WHERE id = ?", id)
    }

    /** All paths of a server are between these two. */
    private fun pathsOf(id: Long) = ServerPath.of(id, "") to ServerPath.of(id, "").dropLast(1) + "0"

    // Songs

    suspend fun songs(id: Long): Map<String, KnownSong> = database.read {
        query("SELECT path, id, modified_ns, size FROM tracks WHERE source = ?", id) { getText(0) to KnownSong(getLong(1), getLong(2), getLong(3)) }.toMap()
    }

    /** Some songs by path, with their titles. */
    suspend fun sampleTitles(id: Long, count: Int): Map<String, String> = database.read {
        query("SELECT path, title FROM tracks WHERE source = ? ORDER BY random() LIMIT ?", id, count) { getText(0) to getText(1) }.toMap()
    }

    suspend fun songCount(id: Long): Int = database.read { query("SELECT count(*) FROM tracks WHERE source = ?", id) { getInt(0) }.single() }

    /** Favorites and places in playlists stay: a server gives a song that comes back its old id. */
    suspend fun removeSongs(paths: List<String>) = database.write {
        for (path in paths) {
            execute("DELETE FROM credits WHERE track_id = (SELECT id FROM tracks WHERE path = ?)", path)
            execute("DELETE FROM tracks WHERE path = ?", path)
        }
    }

    suspend fun setFavorites(id: Long, paths: Collection<String>, mayRemove: Boolean) = database.write {
        val (start, end) = pathsOf(id)
        if (mayRemove) execute("DELETE FROM favorites WHERE path > ? AND path < ?", start, end)
        paths.forEach { execute("INSERT OR IGNORE INTO favorites(path) VALUES (?)", it) }
    }

    /** The stamps of the playlists that came from the server, by their ids there. */
    suspend fun playlistStamps(id: Long): Map<String, String?> = database.read {
        query("SELECT remote_id, stamp FROM playlists WHERE source = ? AND remote_id IS NOT NULL", id) {
            getText(0) to if (isNull(1)) null else getText(1)
        }.toMap()
    }

    /** Unless it [mayRemove] songs, a playlist that would lose one stays as it is. */
    suspend fun savePlaylist(id: Long, remoteId: String, name: String, stamp: String?, paths: List<String>, mayRemove: Boolean) = database.write {
        val known = query("SELECT id FROM playlists WHERE source = ? AND remote_id = ?", id, remoteId) { getLong(0) }.firstOrNull()
        val playlist = if (known == null) {
            execute(
                "INSERT INTO playlists(name, created_ms, source, remote_id, stamp) VALUES (?, ?, ?, ?, ?)",
                name, System.currentTimeMillis(), id, remoteId, stamp,
            )
            query("SELECT last_insert_rowid()") { getLong(0) }.single()
        } else {
            val before = query("SELECT path FROM playlist_entries WHERE playlist_id = ? ORDER BY position, id", known) { getText(0) }
            if (!mayRemove && !paths.toSet().containsAll(before)) return@write
            execute("UPDATE playlists SET name = ?, stamp = ? WHERE id = ?", name, stamp, known)
            if (before == paths) return@write
            execute("DELETE FROM playlist_entries WHERE playlist_id = ?", known)
            known
        }
        paths.forEachIndexed { position, path ->
            execute("INSERT INTO playlist_entries(playlist_id, position, path) VALUES (?, ?, ?)", playlist, position, path)
        }
    }

    suspend fun removePlaylists(id: Long, remoteIds: Collection<String>) = database.write {
        for (remoteId in remoteIds) {
            execute("DELETE FROM playlist_entries WHERE playlist_id = (SELECT id FROM playlists WHERE source = ? AND remote_id = ?)", id, remoteId)
            execute("DELETE FROM playlists WHERE source = ? AND remote_id = ?", id, remoteId)
        }
    }

    // What a server has to hear

    suspend fun addMessage(id: Long, kind: Message.Kind, songId: String, value: Long) = database.write {
        if (kind == Message.Kind.Favorite) execute("DELETE FROM server_messages WHERE source = ? AND kind = ? AND song_id = ?", id, kind.name, songId)
        execute("INSERT INTO server_messages(source, kind, song_id, value) VALUES (?, ?, ?, ?)", id, kind.name, songId, value)
    }

    suspend fun messages(id: Long): List<Message> = database.read {
        query("SELECT id, kind, song_id, value FROM server_messages WHERE source = ? ORDER BY id", id) {
            Message(getLong(0), Message.Kind.valueOf(getText(1)), getText(2), getLong(3))
        }
    }

    suspend fun removeMessage(messageId: Long) = database.write { execute("DELETE FROM server_messages WHERE id = ?", messageId) }

    // Files

    suspend fun files(): List<StoredSong> = database.read {
        query("SELECT f.path, t.id, f.name, f.size, f.is_download, f.used_ms FROM song_files f LEFT JOIN tracks t ON t.path = f.path") {
            StoredSong(getText(0), if (isNull(1)) null else getLong(1), if (isNull(2)) null else getText(2), getLong(3), getBoolean(4), getLong(5))
        }
    }

    suspend fun saveFiles(files: List<StoredSong>) = database.write {
        for (file in files) {
            execute(
                "INSERT OR REPLACE INTO song_files(path, name, size, is_download, used_ms) VALUES (?, ?, ?, ?, ?)",
                file.path, file.name, file.size, file.isDownload, file.usedMs,
            )
        }
    }

    suspend fun forgetFiles(paths: Collection<String>) = database.write { paths.forEach { execute("DELETE FROM song_files WHERE path = ?", it) } }

    companion object {
        val SCHEMA = listOf(
            "ALTER TABLE tracks ADD COLUMN source INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE tracks ADD COLUMN folder_path TEXT NOT NULL DEFAULT ''",
            "CREATE INDEX tracks_source ON tracks(source)",
            "ALTER TABLE playlists ADD COLUMN source INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE playlists ADD COLUMN remote_id TEXT",
            "ALTER TABLE playlists ADD COLUMN stamp TEXT",
            // AUTOINCREMENT: the paths of a server's songs hold its id, and plays and playlists hold on to paths.
            """CREATE TABLE servers(id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT NOT NULL, name TEXT NOT NULL, url TEXT NOT NULL,
                user_name TEXT NOT NULL, account TEXT NOT NULL, details TEXT NOT NULL, mark TEXT, synced_ms INTEGER NOT NULL DEFAULT 0,
                is_offline INTEGER NOT NULL DEFAULT 0, is_shown INTEGER NOT NULL DEFAULT 0)""",
            """CREATE TABLE server_messages(id INTEGER PRIMARY KEY AUTOINCREMENT, source INTEGER NOT NULL, kind TEXT NOT NULL,
                song_id TEXT NOT NULL, value INTEGER NOT NULL)""",
            """CREATE TABLE song_files(path TEXT PRIMARY KEY, name TEXT, size INTEGER NOT NULL, is_download INTEGER NOT NULL,
                used_ms INTEGER NOT NULL) WITHOUT ROWID""",
        )
    }
}
