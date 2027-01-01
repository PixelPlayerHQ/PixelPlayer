package com.pixel.player.data.backup.restore

import com.pixel.player.R
import com.pixel.player.data.backup.format.UnpackedBackup
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupModuleInfo
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupValidationResult
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.data.backup.model.RestoreResult
import com.pixel.player.data.backup.model.ValidationError
import com.pixel.player.data.backup.module.BackupModuleHandler
import com.pixel.player.data.backup.module.BackupSongMetadata
import com.pixel.player.data.backup.validation.ValidationPipeline
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.equalizer.GraphicEqController
import com.pixel.player.data.worker.SyncManager
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.library.YouTubeSongsBackup
import com.pixel.player.utils.userText
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.io.Reader
import java.io.Writer

class RestoreExecutorTest {

    @TempDir
    lateinit var tempDir: File

    /** Holds one text, and keeps a second one waiting on restore, like a section with missing songs. */
    private inner class FakeHandler(override val section: BackupSection) : BackupModuleHandler {
        var data = "old ${section.key}"
        var songMetadata = emptyMap<String, BackupSongMetadata>()
        var beforeRestore: suspend () -> Unit = {}
        var afterRestore: suspend () -> Unit = {}
        var storageFull = false

        override suspend fun export(out: Writer) = out.write(data)
        override suspend fun snapshot(out: Writer) = out.write(data)
        override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) {
            beforeRestore()
            data = payload.readText()
            this.songMetadata = songMetadata
            store.replace(section) { out ->
                out.write("waiting from $data")
                true
            }
            afterRestore()
        }
        override suspend fun rollback(snapshot: Reader) {
            data = ""
            if (storageFull) throw IOException("No space left on device")
            data = snapshot.readText()
        }
    }

    private val context by lazy {
        mockk<android.content.Context> {
            every { filesDir } returns File(tempDir, "files").apply { mkdirs() }
            every { noBackupFilesDir } returns File(tempDir, "no_backup").apply { mkdirs() }
        }
    }
    private val store by lazy { PendingRestoreStore(context) }
    private val favorites = FakeHandler(BackupSection.FAVORITES)
    private val history = FakeHandler(BackupSection.PLAYBACK_HISTORY)
    private val equalizerSettings = FakeHandler(BackupSection.EQUALIZER)
    private val handlers: Map<BackupSection, BackupModuleHandler> =
        listOf(favorites, history, equalizerSettings).associateBy { it.section }
    private val validationPipeline: ValidationPipeline = mockk {
        every { validateModulePayload(any(), any(), any()) } returns BackupValidationResult.Valid
    }
    private val equalizer: GraphicEqController = mockk(relaxed = true)
    private val youTubeSongs: YouTubeSongsBackup = mockk(relaxed = true)

    /** A new instance knows no more than a new process does. */
    private fun executor() = RestoreExecutor(
        validationPipeline = validationPipeline,
        handlers = handlers,
        journal = RestoreJournal(context, handlers, store),
        pendingStore = store,
        pendingRestores = PendingRestores(
            store = store,
            handlers = handlers,
            musicDao = mockk<MusicDao> { every { getSongCount() } returns emptyFlow() },
            syncManager = { mockk<SyncManager> { every { syncProgress } returns emptyFlow() } },
            appScope = CoroutineScope(Job())
        ),
        youTubeSongs = youTubeSongs,
        equalizer = { equalizer }
    )

    private fun undone(section: BackupSection, reason: Int) =
        userText(R.string.restore_error_undone, userText(section.labelRes), userText(reason))

    private fun pendingText(section: BackupSection): String? =
        File(tempDir, "files/pending_restore/${section.key}.json").takeIf { it.exists() }?.readText()

    @Test
    fun `a failing section puts all of them back, with the records that were waiting before`() = runTest {
        store.replace(BackupSection.FAVORITES) { out ->
            out.write("waiting since last week")
            true
        }
        history.afterRestore = { throw IllegalStateException("boom") }

        val result = executor().execute(backup(), plan(BackupSection.FAVORITES, BackupSection.PLAYBACK_HISTORY)) { }

        val failure = assertInstanceOf(RestoreResult.TotalFailure::class.java, result)
        assertEquals(undone(BackupSection.PLAYBACK_HISTORY, R.string.restore_error_section), failure.error)
        assertEquals("old favorites", favorites.data)
        assertEquals("old playback_history", history.data)
        assertEquals("waiting since last week", pendingText(BackupSection.FAVORITES))
        assertEquals(null, pendingText(BackupSection.PLAYBACK_HISTORY))
        assertFalse(RestoreJournal.isInterrupted(context))
    }

    @Test
    fun `leaving the screen does not stop a restore halfway`() = runTest {
        val started = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        val finished = CompletableDeferred<Unit>()
        favorites.beforeRestore = {
            started.complete(Unit)
            proceed.await()
        }
        history.afterRestore = { finished.complete(Unit) }

        val screen = launch {
            executor().execute(backup(), plan(BackupSection.FAVORITES, BackupSection.PLAYBACK_HISTORY)) { }
        }
        started.await()
        screen.cancel()
        proceed.complete(Unit)
        finished.await()
        screen.join()

        assertEquals("new favorites", favorites.data)
        assertEquals("new playback_history", history.data)
        assertFalse(RestoreJournal.isInterrupted(context))
    }

    @Test
    fun `a restore the process died in is undone at the next start`() = runTest {
        // An Error passes the rollback by, as a killed process does.
        history.afterRestore = { throw NotImplementedError("process killed") }
        runCatching {
            executor().execute(backup(), plan(BackupSection.FAVORITES, BackupSection.PLAYBACK_HISTORY)) { }
        }
        assertEquals("new favorites", favorites.data)
        assertTrue(RestoreJournal.isInterrupted(context))

        executor().undoInterrupted()

        assertEquals("old favorites", favorites.data)
        assertEquals("old playback_history", history.data)
        assertEquals(null, pendingText(BackupSection.FAVORITES))
        assertFalse(RestoreJournal.isInterrupted(context))
    }

    @Test
    fun `a section that could not be put back is put back at the next start`() = runTest {
        favorites.storageFull = true
        history.afterRestore = { throw IOException("No space left on device") }

        val result = executor().execute(backup(), plan(BackupSection.FAVORITES, BackupSection.PLAYBACK_HISTORY)) { }

        assertInstanceOf(RestoreResult.PartialFailure::class.java, result)
        assertEquals("", favorites.data)
        assertEquals("old playback_history", history.data)
        assertTrue(RestoreJournal.isInterrupted(context))

        favorites.storageFull = false
        history.data = "changed since"
        executor().undoInterrupted()

        assertEquals("old favorites", favorites.data)
        assertEquals("changed since", history.data)
        assertFalse(RestoreJournal.isInterrupted(context))
    }

    @Test
    fun `another restore keeps the snapshot of a section that is not back yet, unless it restores it`() = runTest {
        favorites.storageFull = true
        favorites.afterRestore = { throw IOException("No space left on device") }
        executor().execute(backup(), plan(BackupSection.FAVORITES)) { }

        assertEquals(RestoreResult.Success, executor().execute(backup(), plan(BackupSection.PLAYBACK_HISTORY)) { })
        // Fails again: what goes back then must not be the empty section this restore started from.
        executor().execute(backup(), plan(BackupSection.FAVORITES)) { }
        favorites.storageFull = false
        executor().undoInterrupted()
        assertEquals("old favorites", favorites.data)

        favorites.storageFull = true
        executor().execute(backup(), plan(BackupSection.FAVORITES)) { }
        favorites.afterRestore = {}
        assertEquals(RestoreResult.Success, executor().execute(backup(), plan(BackupSection.FAVORITES)) { })
        assertEquals("new favorites", favorites.data)
        assertFalse(RestoreJournal.isInterrupted(context))
    }

    @Test
    fun `restored equalizer settings are applied to playback`() = runTest {
        val result = executor().execute(backup(), plan(BackupSection.EQUALIZER)) { }

        assertEquals(RestoreResult.Success, result)
        assertEquals("new equalizer", equalizerSettings.data)
        coVerify(exactly = 1) { equalizer.reload() }
    }

    @Test
    fun `an invalid section is not restored`() = runTest {
        every { validationPipeline.validateModulePayload(BackupSection.FAVORITES, any(), any()) } returns
            BackupValidationResult.Invalid(listOf(ValidationError("INVALID_JSON", "broken")))

        val result = executor().execute(backup(), plan(BackupSection.FAVORITES)) { }

        val failure = assertInstanceOf(RestoreResult.TotalFailure::class.java, result)
        assertEquals(undone(BackupSection.FAVORITES, R.string.backup_error_damaged), failure.error)
        assertEquals("old favorites", favorites.data)
    }

    @Test
    fun `an old backup's sections get the metadata other sections have, restored or not`() = runTest {
        val backup = backup()
        val song = """{"title":"%s","artist":"Artist","album":"Album","duration":200000}"""
        backup.payload("playlists").writeText("""{"playlists":[],"songMetadata":{"1":${song.format("One")}}}""")
        backup.payload("favorites")
            .writeText("""[{"songId":2,"metadata":${song.format("Two")}},{"songId":9,"metadata":null},"bad"]""")
        backup.payload("transitions")
            .writeText("""[{"fromTrackId":"3","toTrackId":"4","fromSong":${song.format("Three")},"toSong":${song.format("Four")}}]""")
        backup.payload("audio_bookmarks").writeText("not json")

        executor().execute(backup, plan(BackupSection.PLAYBACK_HISTORY)) { }

        assertEquals(
            mapOf("1" to "One", "2" to "Two", "3" to "Three", "4" to "Four"),
            history.songMetadata.mapValues { it.value.title }
        )
    }

    private val likedId = YouTubeIds.songId("dQw4w9WgXcQ")
    private val playedId = YouTubeIds.songId("aaaaaaaaaaa")

    private fun backupWithYouTubeSongs(): UnpackedBackup {
        val directory = backup().directory
        File(directory, "favorites.json").writeText("""[{"songId":$likedId}]""")
        File(directory, "playback_history.json").writeText("""[{"songId":"$playedId"}]""")
        File(directory, "${BackupManifest.YOUTUBE_SONGS_KEY}.json").writeText("[]")
        return UnpackedBackup(
            directory, BackupManifest(modules = mapOf(BackupManifest.YOUTUBE_SONGS_KEY to BackupModuleInfo()))
        )
    }

    /** Saves the liked song, then runs [afterSaving]. */
    private fun saveLikedSong(afterSaving: () -> Unit) {
        coEvery { youTubeSongs.restore(any(), any(), any(), any()) } answers {
            arg<(List<String>) -> Unit>(3).invoke(listOf("$likedId"))
            afterSaving()
        }
    }

    @Test
    fun `only the songs of YouTube Music that the restored sections name come back`() = runTest {
        executor().execute(backupWithYouTubeSongs(), plan(BackupSection.FAVORITES)) { }

        coVerify(exactly = 1) { youTubeSongs.restore(any(), setOf(likedId), setOf(BackupSection.FAVORITES), any()) }

        executor().execute(backupWithYouTubeSongs(), plan(BackupSection.EQUALIZER)) { }

        coVerify(exactly = 1) { youTubeSongs.restore(any(), emptySet(), setOf(BackupSection.EQUALIZER), any()) }
    }

    @Test
    fun `when the songs of YouTube Music can't be restored, neither are the sections that name them`() = runTest {
        saveLikedSong { throw IOException("No space left on device") }

        val result = executor().execute(backupWithYouTubeSongs(), plan(BackupSection.FAVORITES)) { }

        assertInstanceOf(RestoreResult.TotalFailure::class.java, result)
        assertEquals("old favorites", favorites.data)
        coVerify(exactly = 1) { youTubeSongs.undoRestore(listOf("$likedId")) }
        coVerify(exactly = 0) { youTubeSongs.forgetReplacedHistory(any()) }
        assertFalse(RestoreJournal.isInterrupted(context))
    }

    @Test
    fun `songs of YouTube Music saved by a restore the process died in are taken out at the next start`() = runTest {
        saveLikedSong { throw NotImplementedError("process killed") }
        runCatching { executor().execute(backupWithYouTubeSongs(), plan(BackupSection.FAVORITES)) { } }
        coVerify(exactly = 0) { youTubeSongs.undoRestore(any()) }

        executor().undoInterrupted()

        assertEquals("old favorites", favorites.data)
        coVerify(exactly = 1) { youTubeSongs.undoRestore(listOf("$likedId")) }
        // A later restore has nothing of this one to take out.
        saveLikedSong { }
        assertEquals(RestoreResult.Success, executor().execute(backupWithYouTubeSongs(), plan(BackupSection.FAVORITES)) { })
        executor().undoInterrupted()
        coVerify(exactly = 1) { youTubeSongs.undoRestore(any()) }
    }

    @Test
    fun `songs of YouTube Music that can't be taken out are taken out at the next start, before their sections are put back`() = runTest {
        saveLikedSong { throw IOException("No space left on device") }
        coEvery { youTubeSongs.undoRestore(any()) } throws IOException("database is locked")

        val result = executor().execute(backupWithYouTubeSongs(), plan(BackupSection.FAVORITES)) { }

        assertFalse(assertInstanceOf(RestoreResult.PartialFailure::class.java, result).rolledBack)
        assertTrue(RestoreJournal.isInterrupted(context))

        // Another restore must not forget them either.
        assertInstanceOf(
            RestoreResult.TotalFailure::class.java,
            executor().execute(backupWithYouTubeSongs(), plan(BackupSection.EQUALIZER)) { }
        )
        assertEquals("old ${BackupSection.EQUALIZER.key}", equalizerSettings.data)

        var favoritesWhenTakenOut: String? = null
        coEvery { youTubeSongs.undoRestore(listOf("$likedId")) } answers { favoritesWhenTakenOut = favorites.data }
        executor().undoInterrupted()

        assertTrue(favoritesWhenTakenOut != null && favoritesWhenTakenOut != "old ${BackupSection.FAVORITES.key}")
        assertEquals("old ${BackupSection.FAVORITES.key}", favorites.data)
        assertFalse(RestoreJournal.isInterrupted(context))
    }

    /** An unpacked backup whose sections hold "new <key>". */
    private fun backup(): UnpackedBackup {
        val directory = File(tempDir, "unpacked").apply { mkdirs() }
        handlers.keys.forEach { File(directory, "${it.key}.json").writeText("new ${it.key}") }
        return UnpackedBackup(directory, BackupManifest())
    }

    private fun plan(vararg sections: BackupSection): RestorePlan {
        val selected = sections.toSet()
        return RestorePlan(BackupManifest(), "content://backup", selected, selected, moduleDetails = emptyMap())
    }
}
