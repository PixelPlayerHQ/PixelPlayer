package com.pixel.player.data.backup.restore

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.pixel.player.data.backup.format.UnpackedBackup
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.module.BackupSongMetadata
import com.pixel.player.data.backup.module.readObjects
import timber.log.Timber
import java.io.File

private const val TAG = "BackupSongTable"

/**
 * What the backup knows about the songs its sections name, by backup song id.
 *
 * Backups from before the shared table only describe the songs in playlists, favorites, transition
 * rules and bookmarks. Those descriptions still tell whether an id means the same song here, so
 * they are used for the other sections too, whether or not theirs is being restored.
 */
internal fun UnpackedBackup.readSongMetadata(): Map<String, BackupSongMetadata> {
    val table = payload(BackupManifest.SONG_METADATA_KEY)
    if (table.exists()) return table.readJson { readSongs(it) }

    val songs = HashMap<String, BackupSongMetadata>()
    readSection(BackupSection.PLAYLISTS) { reader ->
        // Older playlists sections are an array of preferences, which describes no songs.
        if (reader.peek() != JsonToken.BEGIN_OBJECT) return@readSection
        reader.beginObject()
        while (reader.hasNext()) {
            if (reader.nextName() == "songMetadata" && reader.peek() == JsonToken.BEGIN_OBJECT) {
                songs += readSongs(reader)
            } else {
                reader.skipValue()
            }
        }
        reader.endObject()
    }
    readSection(BackupSection.FAVORITES) { reader ->
        readObjects(reader).forEach { songs.addFrom(it, idField = "songId", songField = "metadata") }
    }
    readSection(BackupSection.TRANSITIONS) { reader ->
        readObjects(reader).forEach {
            songs.addFrom(it, idField = "fromTrackId", songField = "fromSong")
            songs.addFrom(it, idField = "toTrackId", songField = "toSong")
        }
    }
    readSection(BackupSection.AUDIO_BOOKMARKS) { reader ->
        readObjects(reader).forEach { songs.addFrom(it, idField = "songId", songField = "song") }
    }
    return songs
}

/** A section that can't be read only costs its descriptions here; restoring it reports the problem. */
private fun UnpackedBackup.readSection(section: BackupSection, read: (JsonReader) -> Unit) {
    val payload = payload(section.key)
    if (!payload.exists()) return
    try {
        payload.readJson(read)
    } catch (e: Exception) {
        Timber.tag(TAG).w(e, "No song metadata from ${section.key}")
    }
}

private fun <T> File.readJson(read: (JsonReader) -> T): T = JsonReader(bufferedReader()).use(read)

private fun readSongs(reader: JsonReader): Map<String, BackupSongMetadata> {
    val songs = HashMap<String, BackupSongMetadata>()
    reader.beginObject()
    while (reader.hasNext()) {
        val songId = reader.nextName()
        JsonParser.parseReader(reader).toSongMetadata()?.let { songs[songId] = it }
    }
    reader.endObject()
    return songs
}

private fun MutableMap<String, BackupSongMetadata>.addFrom(entry: JsonObject, idField: String, songField: String) {
    val songId = entry.primitive(idField) ?: return
    val song = entry.get(songField)?.toSongMetadata() ?: return
    put(songId, song)
}

internal fun JsonElement.toSongMetadata(): BackupSongMetadata? {
    if (!isJsonObject) return null
    val song = asJsonObject
    return BackupSongMetadata(
        title = song.primitive("title") ?: return null,
        artist = song.primitive("artist") ?: return null,
        album = song.primitive("album").orEmpty(),
        duration = song.primitive("duration")?.toDoubleOrNull()?.toLong() ?: 0L,
        path = song.primitive("path")
    )
}

private fun JsonObject.primitive(field: String): String? =
    get(field)?.takeIf { it.isJsonPrimitive }?.asString
