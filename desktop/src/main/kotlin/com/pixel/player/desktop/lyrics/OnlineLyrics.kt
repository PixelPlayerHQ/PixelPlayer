package com.pixel.player.desktop.lyrics

import androidx.compose.runtime.Immutable
import com.pixel.player.data.model.Lyrics
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.server.Http
import com.pixel.player.utils.LyricsUtils
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lyrics that a person can choose. */
@Immutable
class FoundLyrics internal constructor(
    val title: String,
    val artist: String,
    val durationMs: Long,
    val isSynced: Boolean,
    internal val text: String,
)

/** What came back from a search by hand. */
sealed interface LyricsAnswer {
    /** The one that fits the song best is the first. Empty when LRCLIB has none. */
    @Immutable
    data class Found(val lyrics: List<FoundLyrics>) : LyricsAnswer
    data object Offline : LyricsAnswer
    data object NoAnswer : LyricsAnswer
}

/**
 * Lyrics from LRCLIB. They are kept in [folder], one file per song, and never written to music files:
 *
 *     12.chosen.lrc   what a person chose, which comes before everything else
 *     12.lrc          what was found without asking
 *     12.none         there was nothing for these names at this time
 */
class OnlineLyrics internal constructor(
    private val folder: Path,
    http: Http,
    address: String = "https://lrclib.net",
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lrcLib = LrcLib(http, address)

    suspend fun chosen(track: Track): Lyrics? = withContext(Dispatchers.IO) { read(track, CHOSEN)?.let(::parse) }
    suspend fun found(track: Track): Lyrics? = withContext(Dispatchers.IO) { read(track, FOUND)?.let(::parse) }

    /** Looks for the lyrics of [track] and keeps them. The names of a song without any are not sent again for a week. */
    suspend fun lookUp(track: Track): Lyrics? = withContext(Dispatchers.IO) {
        if (track.durationMs <= 0 || isKnownMiss(track)) return@withContext null
        for (request in LyricsMatching.requests(track)) {
            val records = try {
                lrcLib.search(request)
            } catch (e: LrcLibFailure) {
                System.err.println("Lyrics: $e")
                return@withContext null
            }
            for (record in LyricsMatching.best(track, records)) {
                val text = record.text ?: continue
                val lyrics = parse(text) ?: continue
                write(track, FOUND, text)
                return@withContext lyrics
            }
        }
        write(track, NONE, "${now()}\n${namesOf(track)}")
        null
    }

    /** Sends [text] and nothing else. [track] only decides about the order. */
    suspend fun search(text: String, track: Track): LyricsAnswer = withContext(Dispatchers.IO) {
        val records = try {
            lrcLib.search(LyricsMatching.Request(query = text))
        } catch (e: LrcLibFailure) {
            return@withContext if (e.isOffline) LyricsAnswer.Offline else LyricsAnswer.NoAnswer
        }
        LyricsAnswer.Found(
            LyricsMatching.sorted(track, records).mapNotNull { record ->
                record.text?.let { FoundLyrics(record.title, record.artistName, (record.duration * 1000).toLong(), record.isSynced, it) }
            },
        )
    }

    suspend fun choose(track: Track, lyrics: FoundLyrics) = withContext(Dispatchers.IO) { write(track, CHOSEN, lyrics.text) }

    private fun isKnownMiss(track: Track): Boolean {
        val lines = read(track, NONE)?.split('\n', limit = 2) ?: return false
        val age = now() - (lines[0].toLongOrNull() ?: return false)
        return lines.getOrNull(1) == namesOf(track) && age in 0 until MISS_MS
    }

    /** New tags are worth a new question. */
    private fun namesOf(track: Track) = "${track.title}\n${track.artist}\n${track.durationMs / 1000}"

    private fun parse(text: String): Lyrics? = LyricsUtils.parseLyrics(text).copy(areFromRemote = true)
        .takeIf { lyrics -> !lyrics.synced.isNullOrEmpty() || lyrics.plain.orEmpty().any { it.isNotBlank() } }

    private fun read(track: Track, kind: String): String? {
        val file = folder.resolve("${track.id}.$kind")
        return try {
            if (Files.exists(file)) Files.readString(file) else null
        } catch (e: IOException) {
            System.err.println("Lyrics: can't read $file: $e")
            null
        }
    }

    private fun write(track: Track, kind: String, text: String) {
        val file = folder.resolve("${track.id}.$kind")
        try {
            Files.createDirectories(folder)
            val part = file.resolveSibling("${file.fileName}.part")
            Files.writeString(part, text)
            Files.move(part, file, REPLACE_EXISTING, ATOMIC_MOVE)
        } catch (e: IOException) {
            System.err.println("Lyrics: can't save $file: $e")
        }
    }

    internal companion object {
        /** The words that a search for [track] begins with. */
        fun queryFor(track: Track): String = LyricsMatching.queryFor(track)

        private const val CHOSEN = "chosen.lrc"
        private const val FOUND = "lrc"
        private const val NONE = "none"
        private val MISS_MS = 7.days.inWholeMilliseconds
    }
}
