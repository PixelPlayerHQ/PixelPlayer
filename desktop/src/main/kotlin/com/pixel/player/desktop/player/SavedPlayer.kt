package com.pixel.player.desktop.player

import com.pixel.player.desktop.model.Track
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** What changes often; [SavedQueue] holds what is large. */
@Serializable
internal data class SavedPlayback(
    val settings: PlayerSettings = PlayerSettings(),
    val index: Int = -1,
    val positionMs: Long = 0,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    val deviceId: String? = null,
)

/** [unshuffledOrder] is where each song goes when shuffle is switched off, as indices of [tracks]. */
@Serializable
internal data class SavedQueue(
    val tracks: List<Track> = emptyList(),
    val unshuffledOrder: List<Int> = emptyList(),
    val source: String = "",
)

/** The two files in [folder]. A file that cannot be read counts as missing. */
internal class PlayerFiles(private val folder: Path) {
    private val json = Json { ignoreUnknownKeys = true }

    fun readPlayback(): SavedPlayback = read(PLAYBACK, SavedPlayback.serializer()) ?: SavedPlayback()
    fun readQueue(): SavedQueue = read(QUEUE, SavedQueue.serializer()) ?: SavedQueue()
    fun write(playback: SavedPlayback) = write(PLAYBACK, SavedPlayback.serializer(), playback)
    fun write(queue: SavedQueue) = write(QUEUE, SavedQueue.serializer(), queue)

    private fun <T> read(name: String, serializer: KSerializer<T>): T? {
        val file = folder.resolve(name)
        if (!file.exists()) return null
        return runCatching { json.decodeFromString(serializer, file.readText()) }
            .onFailure { System.err.println("Player: $name is not readable: $it") }
            .getOrNull()
    }

    private fun <T> write(name: String, serializer: KSerializer<T>, value: T) {
        runCatching {
            folder.createDirectories()
            // Whole or not at all, also when the app is killed in between.
            val part = folder.resolve("$name.part")
            part.writeText(json.encodeToString(serializer, value))
            Files.move(part, folder.resolve(name), ATOMIC_MOVE)
        }.onFailure { System.err.println("Player: $name was not saved: $it") }
    }

    private companion object {
        const val PLAYBACK = "player.json"
        const val QUEUE = "queue.json"
    }
}
