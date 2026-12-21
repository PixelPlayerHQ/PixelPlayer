package com.lostf1sh.pixelplayeross.ui.glancewidget

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.SyncedLine
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.io.OutputStream

/**
 * The two lyric lines the lyrics widget shows, persisted apart from [PlayerInfoStateDefinition]
 * so a line change rewrites a few bytes instead of the whole player state with its artwork.
 *
 * [songTitle] ties the lines to a song: the widget ignores lines left over from another one.
 */
@Serializable
data class LyricsWidgetLines(
    val songTitle: String = "",
    val current: String = "",
    val next: String = "",
    val hasLyrics: Boolean = false,
)

/** Which line plays at a position, and when the next one starts. */
internal data class LyricsLineSnapshot(
    /** Index into the synced lines; -1 before the first one, 0 for plain lyrics. */
    val lineIndex: Int,
    val current: String,
    val next: String,
    /** Lyrics time of the next synced line, or null when nothing changes any more. */
    val nextChangeAtMs: Long?,
    val hasLyrics: Boolean,
)

internal object LyricsLineResolver {

    private val NONE = LyricsLineSnapshot(-1, "", "", null, hasLyrics = false)

    /**
     * Synced lyrics give the line at [positionMs] (already shifted by the song's sync offset) and
     * the next non-blank one; plain lyrics give their first two lines.
     */
    fun snapshot(lyrics: Lyrics?, positionMs: Long): LyricsLineSnapshot {
        val synced = lyrics?.synced
        if (!synced.isNullOrEmpty()) {
            val index = lastLineAtOrBefore(synced, positionMs)
            return LyricsLineSnapshot(
                lineIndex = index,
                current = synced.getOrNull(index)?.line?.trim().orEmpty(),
                next = nextNonBlank(synced, index + 1),
                nextChangeAtMs = synced.getOrNull(index + 1)?.time?.toLong(),
                hasLyrics = true,
            )
        }
        val plain = lyrics?.plain?.asSequence()?.map(String::trim)?.filter(String::isNotEmpty)?.take(2)?.toList()
        if (!plain.isNullOrEmpty()) {
            return LyricsLineSnapshot(
                lineIndex = 0,
                current = plain[0],
                next = plain.getOrElse(1) { "" },
                nextChangeAtMs = null,
                hasLyrics = true,
            )
        }
        return NONE
    }

    private fun lastLineAtOrBefore(lines: List<SyncedLine>, positionMs: Long): Int {
        var low = 0
        var high = lines.lastIndex
        var found = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].time <= positionMs) {
                found = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return found
    }

    private fun nextNonBlank(lines: List<SyncedLine>, from: Int): String {
        for (i in from until lines.size) {
            val text = lines[i].line.trim()
            if (text.isNotEmpty()) return text
        }
        return ""
    }
}

internal object LyricsWidgetLineStore {
    private const val FILE_NAME = "pixelPlayLyricsWidgetLines_v1_json"

    private val json = Json { ignoreUnknownKeys = true }

    private val Context.lyricsWidgetLines: DataStore<LyricsWidgetLines> by dataStore(
        fileName = FILE_NAME,
        corruptionHandler = ReplaceFileCorruptionHandler { LyricsWidgetLines() },
        serializer = object : Serializer<LyricsWidgetLines> {
            override val defaultValue = LyricsWidgetLines()

            override suspend fun readFrom(input: InputStream): LyricsWidgetLines {
                val text = input.bufferedReader().use { it.readText() }
                if (text.isBlank()) return defaultValue
                return try {
                    json.decodeFromString(text)
                } catch (e: SerializationException) {
                    throw CorruptionException("Cannot read lyrics widget lines.", e)
                }
            }

            override suspend fun writeTo(t: LyricsWidgetLines, output: OutputStream) {
                output.bufferedWriter().use { it.write(json.encodeToString(t)) }
            }
        }
    )

    fun of(context: Context): DataStore<LyricsWidgetLines> = context.applicationContext.lyricsWidgetLines
}
