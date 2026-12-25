package com.pixel.player.data.jellyfin

import android.content.Context
import com.pixel.player.data.jellyfin.model.JellyfinSong
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** What a library sync reads: a staged page only continues a sync of the same account and libraries. */
@Serializable
internal data class JellyfinLibraryRun(val accountKey: String, val libraryIds: List<String?>, val startedAtMs: Long)

/**
 * One page of the library's songs.
 *
 * @property libraryId The library it was asked for, null when all are read at once.
 * @property endIndex How many of the library's items have been read with this page.
 * @property lastItemId The server id of the last of them, null in an empty library.
 * @property isLast Whether the server had no more.
 * @property totalCount How many songs the server counted when it sent the page.
 * @property unreadableCount How many of the page's items are missing from [songs].
 */
@Serializable
internal data class JellyfinLibraryPage(
    val libraryId: String?,
    val endIndex: Int,
    val lastItemId: String?,
    val isLast: Boolean,
    val totalCount: Int,
    val unreadableCount: Int,
    val songs: List<JellyfinSong>
)

/**
 * The pages an unfinished library sync has already read, so that a sync Android stopped goes on
 * from there instead of from the first song.
 *
 * Used by one sync at a time ([JellyfinRepository] holds a lock). Kept in the cache, as a page is
 * only read back when a sync resumes; Android may delete any of the files when it needs the space.
 */
@Singleton
class JellyfinLibraryStaging internal constructor(private val directory: File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.cacheDir, DIRECTORY_NAME))

    private val json = Json { ignoreUnknownKeys = true }

    /** The staged pages of the unfinished sync of [accountKey] and [libraryIds], in the order they were read. */
    internal fun resume(accountKey: String, libraryIds: List<String?>, nowMs: Long): List<JellyfinLibraryPage> {
        val run = read<JellyfinLibraryRun>(runFile)
        val resumable = run != null && run.accountKey == accountKey && run.libraryIds == libraryIds &&
            nowMs - run.startedAtMs in 0..MAX_AGE_MS
        if (!resumable) {
            clear()
            write(runFile, JellyfinLibraryRun(accountKey, libraryIds, nowMs))
            return emptyList()
        }
        val pages = generateSequence(0) { it + 1 }.map { read<JellyfinLibraryPage>(pageFile(it)) }
            .takeWhile { it != null }.filterNotNull().toList()
        // Pages after a missing one don't have to fit what is read in its place.
        val kept = pages.indices.mapTo(hashSetOf(runFile.name)) { pageFile(it).name }
        directory.listFiles()?.filter { it.name !in kept }?.forEach(File::delete)
        return pages
    }

    /** Keeps [page] as the [index]th page of the sync [resume] was last called for. */
    internal fun add(index: Int, page: JellyfinLibraryPage) = write(pageFile(index), page)

    fun clear() {
        directory.deleteRecursively()
    }

    private val runFile get() = File(directory, "run.json")

    private fun pageFile(index: Int) = File(directory, "page_$index.json")

    private inline fun <reified T> read(file: File): T? = try {
        if (file.isFile) json.decodeFromString<T>(file.readText()) else null
    } catch (e: IOException) {
        Timber.w(e, "$TAG: Could not read ${file.name}")
        null
    } catch (e: SerializationException) {
        Timber.w(e, "$TAG: ${file.name} is damaged")
        null
    }

    /** Staging only saves work, so a failed write (e.g. a full disk) must not fail the sync. */
    private inline fun <reified T> write(file: File, value: T) {
        try {
            directory.mkdirs()
            val temp = File(directory, "${file.name}.tmp")
            temp.writeText(json.encodeToString(value))
            if (!temp.renameTo(file)) throw IOException("Could not replace ${file.name}")
        } catch (e: IOException) {
            Timber.w(e, "$TAG: Could not write ${file.name}")
        }
    }

    private companion object {
        const val TAG = "JellyfinLibraryStaging"
        const val DIRECTORY_NAME = "jellyfin_library_sync"

        /** Older pages describe a library that has likely changed since. */
        const val MAX_AGE_MS = 6 * 60 * 60 * 1000L
    }
}
