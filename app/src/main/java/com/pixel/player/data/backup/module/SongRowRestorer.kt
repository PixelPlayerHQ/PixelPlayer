package com.pixel.player.data.backup.module

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonWriter
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import timber.log.Timber
import java.io.Reader
import java.io.Writer

/** A restored [row] and this library's id for its song. */
internal data class RestoredRow<T>(val songId: String, val row: T)

/**
 * Moves the rows of one section from the song ids of a backup to those of this library. Rows whose
 * song isn't here yet wait in the [PendingRestoreStore], as `{"songs": {id: metadata}, "rows": []}`.
 * The songs are written first, because all of them are needed to match the first row.
 */
internal class SongRowRestorer<T : Any>(
    private val section: BackupSection,
    private val rowType: Class<T>,
    private val store: PendingRestoreStore,
    private val gson: Gson,
    private val songIdOf: (T) -> String,
    private val findSong: (BackupSongResolver.Matcher, String) -> String? = BackupSongResolver.Matcher::match
) {
    /**
     * Passes the [rows] of a backup to [add] in batches, and keeps those without a song for
     * [applyPending] in place of the ones an earlier restore left.
     */
    suspend fun restore(
        rows: Iterator<T>,
        matcher: BackupSongResolver.Matcher,
        add: suspend (List<RestoredRow<T>>) -> Unit
    ) = store.replace(section) { out -> distribute(rows, matcher, out, add) }

    /**
     * Passes the [waiting] rows whose song the library has by now to [add]. A row can be passed
     * again when the app dies right after, so adding it twice must do no harm.
     */
    suspend fun applyPending(
        waiting: PendingRestoreStore.Records,
        songResolver: BackupSongResolver,
        add: suspend (List<RestoredRow<T>>) -> Unit
    ) {
        waiting.read { input ->
            val json = JsonReader(input)
            json.beginObject()
            check(json.nextName() == SONGS)
            val songs: Map<String, BackupSongMetadata> = gson.fromJson(json, SONGS_TYPE)
            val matcher = songResolver.matcher(songs)
            if (matcher.hasLibrary) {
                check(json.nextName() == ROWS)
                json.beginArray()
                val rows = iterator<T> {
                    while (json.hasNext()) yield(gson.fromJson(json, rowType))
                }
                waiting.update { out -> distribute(rows, matcher, out, add) }
            }
        }
    }

    /** Writes the rows left waiting to [out], and returns whether there are any. */
    private suspend fun distribute(
        rows: Iterator<T>,
        matcher: BackupSongResolver.Matcher,
        out: Writer,
        add: suspend (List<RestoredRow<T>>) -> Unit
    ): Boolean {
        val json = JsonWriter(out)
        json.beginObject()
        json.name(SONGS)
        gson.toJson(matcher.songsForLater(), SONGS_TYPE, json)
        json.name(ROWS).beginArray()

        var added = 0
        var waiting = 0
        var dropped = 0
        var batch = ArrayList<RestoredRow<T>>()
        for (row in rows) {
            val backupSongId = songIdOf(row)
            val songId = findSong(matcher, backupSongId)
            if (songId != null) {
                batch.add(RestoredRow(songId, row))
                added++
                if (batch.size == BATCH_SIZE) {
                    add(batch)
                    batch = ArrayList()
                }
            } else if (matcher.canMatchLater(backupSongId)) {
                gson.toJson(row, rowType, json)
                waiting++
            } else {
                dropped++
            }
        }
        if (batch.isNotEmpty()) add(batch)

        json.endArray().endObject()
        json.flush()
        if (waiting + dropped > 0) {
            Timber.tag(TAG).i("Restored ${section.key}: $added matched, $waiting waiting for their songs, $dropped dropped")
        }
        return waiting > 0
    }

    private companion object {
        const val TAG = "SongRowRestorer"
        const val SONGS = "songs"
        const val ROWS = "rows"
        const val BATCH_SIZE = 100
        val SONGS_TYPE = TypeToken.getParameterized(
            Map::class.java, String::class.java, BackupSongMetadata::class.java
        ).type
    }
}

/** The objects of the JSON array in [payload], read one at a time. Anything else in it is skipped. */
internal fun readObjects(payload: Reader): Iterator<JsonObject> = readObjects(JsonReader(payload))

internal fun readObjects(json: JsonReader): Iterator<JsonObject> = iterator {
    json.beginArray()
    while (json.hasNext()) {
        val element = JsonParser.parseReader(json)
        if (element.isJsonObject) yield(element.asJsonObject)
    }
    json.endArray()
}
