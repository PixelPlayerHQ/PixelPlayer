package com.pixel.player.desktop.library

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import com.pixel.player.desktop.engine.MediaProbe
import com.pixel.player.desktop.server.ServerException
import com.pixel.player.desktop.server.ServerPath
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.io.path.name
import kotlin.io.path.useDirectoryEntries
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.impl.use

/**
 * Songs with the same picture share one cover, in memory and on disk, whose key is a hash of the
 * encoded picture. [directory] holds the scaled copies and may be deleted at any time.
 */
internal class CoversImpl(
    private val index: LibraryIndex,
    private val probe: MediaProbe,
    private val directory: Path,
    maxBytes: Long = 16L shl 20,
    /** Gets the cover of a song on a server, scaled to about a size. Null if there is none. */
    private val askServer: suspend (path: String, cover: String, sizePx: Int) -> ByteArray? = { _, _, _ -> null },
) : Covers {
    /** Cover keys of the tracks seen so far, [NO_COVER] for one without. */
    private val coverKeys = ConcurrentHashMap<Long, Long>()
    private val memory = BitmapCache(maxBytes)
    private val loads = KeyedLock()
    private val dispatcher = Dispatchers.IO.limitedParallelism(3)

    val memoryBytes: Long get() = memory.bytes

    override fun cached(trackId: Long, sizePx: Int): ImageBitmap? {
        val cover = coverKeys[trackId] ?: return null
        return if (cover == NO_COVER) null else memory[cover or memorySize(sizePx)]
    }

    override suspend fun load(trackId: Long, sizePx: Int): ImageBitmap? = lend {
        val size = memorySize(sizePx)
        withCover(trackId) { cover -> image(cover.key or size) { scaledCover(trackId, cover, size.toInt()) } }
    }

    override fun release(image: ImageBitmap) = memory.release(image)

    override suspend fun backdrop(trackId: Long): ImageBitmap? = lend {
        withCover(trackId) { cover -> image(cover.key or BACKDROP) { scaledCover(trackId, cover, SMALL)?.use(CoverImages::blurred) } }
    }

    override suspend fun seedColor(trackId: Long): Int? = lookOf(trackId)?.seedColor

    override suspend fun isRoundCover(trackId: Long): Boolean = lookOf(trackId)?.isRound == true

    private suspend fun lookOf(trackId: Long): CoverLook? = withContext(dispatcher) {
        withCover(trackId) { cover ->
            index.coverLook(cover.key) ?: loads.withLock(cover.key) {
                index.coverLook(cover.key) ?: scaledCover(trackId, cover, SMALL)?.use(CoverImages::lookOf)
                    ?.also { index.setCoverLook(cover.key, it) }
            }
        }
    }

    /** The covers of these tracks may have changed. */
    fun forget(trackIds: Collection<Long>) = trackIds.forEach(coverKeys::remove)

    /** Deletes the scaled copies that no track needs any more. */
    suspend fun deleteUnused() = withContext(dispatcher) {
        if (!Files.isDirectory(directory)) return@withContext
        val used = index.coverKeys().mapTo(HashSet()) { it.toHexString() }
        directory.useDirectoryEntries { files ->
            files.filter { it.name.substringBefore('-') !in used }.forEach(Files::deleteIfExists)
        }
        index.forgetUnusedCoverLooks()
    }

    fun clearMemory() = memory.clear()

    /** What [load] returns belongs to the caller, unless that was cancelled meanwhile and never gets it. */
    private suspend fun lend(load: suspend () -> ImageBitmap?): ImageBitmap? {
        var image: ImageBitmap? = null
        try {
            return withContext(dispatcher) { load().also { image = it } }
        } catch (e: CancellationException) {
            image?.let(::release)
            throw e
        }
    }

    private suspend fun image(key: Long, make: suspend () -> Bitmap?): ImageBitmap? =
        memory[key] ?: loads.withLock(key) { memory[key] ?: make()?.let { memory.put(key, it) } }

    /** [encoded] is there if the cover had to be read to find its key. */
    private class Cover(val key: Long, val source: CoverSource?, val encoded: ByteArray?)

    /**
     * The key of a new cover becomes known when [use] has made something of it. Whoever knew it before
     * would find no copy yet and read the song once more.
     */
    private suspend fun <T : Any> withCover(trackId: Long, use: suspend (Cover) -> T?): T? {
        val known = coverKeys[trackId]
        if (known != null) return if (known == NO_COVER) null else use(Cover(known, null, null))
        return loads.withLock(-trackId) {
            val cover = identify(trackId) ?: return@withLock null
            val result = use(cover) ?: return@withLock null
            // To its end, so that the caller gets the result and can give it back.
            if (cover.source != null && cover.encoded != null) {
                withContext(NonCancellable) { remember(trackId, cover.source, cover.key) }
            }
            result
        }
    }

    private suspend fun identify(trackId: Long): Cover? {
        val source = index.coverSource(trackId) ?: return null
        val known = source.key
        if (known != null) {
            coverKeys[trackId] = known
            return if (known == NO_COVER) null else Cover(known, source, null)
        }
        if (ServerPath.serverOf(source.path) != 0L) return null.also { coverKeys[trackId] = NO_COVER }
        val encoded = read(source)
        // A file that can't be read now, say on a drive that is gone, may still have a cover later.
        if (encoded == null && !Files.exists(Path.of(source.path))) return null
        if (encoded != null) return Cover(hash(encoded), source, encoded)
        remember(trackId, source, NO_COVER)
        return null
    }

    private suspend fun remember(trackId: Long, source: CoverSource, key: Long) {
        if (index.setCoverKey(trackId, source, key)) coverKeys[trackId] = key
    }

    private fun read(source: CoverSource): ByteArray? {
        val embedded = if (source.isEmbedded) probe.cover(source.path) else null
        return embedded ?: source.folderCover?.let { readFile(Path.of(it)) }
    }

    /** From the copy on disk if there is one of that size class, else from the song, which makes one. */
    private suspend fun scaledCover(trackId: Long, cover: Cover, size: Int): Bitmap? {
        val storedSize = if (size <= SMALL) SMALL else MEDIUM
        val isStored = size <= MEDIUM
        val file = directory.resolve("${cover.key.toHexString()}-$storedSize.webp")
        val stored = (if (isStored) readFile(file) else null)?.let { CoverImages.decode(it) }
        val largest = stored ?: run {
            val source = cover.source ?: index.coverSource(trackId) ?: return null
            val encoded = when {
                cover.encoded != null -> cover.encoded
                ServerPath.serverOf(source.path) == 0L -> read(source) ?: return null
                // Without an answer, there may be one the next time.
                else -> try {
                    askServer(source.path, source.folderCover ?: return null, if (isStored) storedSize else size)
                } catch (_: ServerException) {
                    return null
                }
            }
            val scaled = encoded?.let { CoverImages.scaled(it, if (isStored) storedSize else size) }
            if (scaled == null) {
                // Not to be read again each time the song comes into view.
                remember(trackId, source, NO_COVER)
                return null
            }
            if (isStored) CoverImages.encodeWebp(scaled)?.let { store(file, it) }
            scaled
        }
        return if (largest.width <= size) largest else largest.use { CoverImages.scaled(it, size) }
    }

    private fun readFile(file: Path): ByteArray? = try {
        Files.readAllBytes(file)
    } catch (_: NoSuchFileException) {
        null
    } catch (e: IOException) {
        logWarning("Can't read $file: $e")
        null
    }

    private fun store(file: Path, bytes: ByteArray) {
        try {
            Files.createDirectories(directory)
            val unfinished = Files.createTempFile(directory, "new-", null)
            Files.write(unfinished, bytes)
            Files.move(unfinished, file, REPLACE_EXISTING)
        } catch (e: IOException) {
            logWarning("Can't store a cover: $e")
        }
    }

    companion object {
        private const val NO_COVER = 0L

        /** Up to here a bitmap has exactly the size that was asked for. */
        private const val SMALL = 160

        /** The albums on a screen with two pixels per point, in any window. Copies of this size are on disk. */
        private const val MEDIUM = 512

        /** The side panel. */
        private const val LARGE = 768

        /** The player over the whole window. */
        private const val HUGE = 1400

        /** The low bits of a key tell the sizes of one cover apart. */
        private const val SIZE_BITS = 0xFFFL
        private const val BACKDROP = 0xFFFL

        private fun memorySize(sizePx: Int): Long = when {
            sizePx <= SMALL -> sizePx.coerceAtLeast(1)
            sizePx <= MEDIUM -> MEDIUM
            sizePx <= LARGE -> LARGE
            else -> HUGE
        }.toLong()

        fun hash(encoded: ByteArray): Long {
            val digest = MessageDigest.getInstance("SHA-256").digest(encoded)
            val key = ByteBuffer.wrap(digest).long and SIZE_BITS.inv()
            return if (key == NO_COVER) SIZE_BITS + 1 else key
        }
    }
}

/** For a cover that is not here yet: [name] stands for what is in it. */
internal fun coverKey(name: String): Long = CoversImpl.hash(name.encodeToByteArray())

/** Runs one block per key at a time. */
private class KeyedLock {
    private class Entry(val mutex: Mutex = Mutex(), var holders: Int = 0)

    private val entries = HashMap<Long, Entry>()

    suspend fun <T> withLock(key: Long, block: suspend () -> T): T {
        val entry = synchronized(entries) { entries.getOrPut(key, ::Entry).also { it.holders++ } }
        try {
            return entry.mutex.withLock { block() }
        } finally {
            synchronized(entries) { if (--entry.holders == 0) entries.remove(key) }
        }
    }
}
