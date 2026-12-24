package com.pixel.player.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.media.MetadataEditError
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.data.model.Song
import com.pixel.player.di.DispatcherProvider
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BulkTagEditorTest {

    private val songs = List(3) { Song.emptySong().copy(id = "${it + 1}", title = "Song ${it + 1}") }
    private val changes = SongTagChanges(genre = "Rock")
    private val metadataEditStateHolder = mockk<MetadataEditStateHolder>()

    /** Completes when the files may be written. */
    private val mayWrite = CompletableDeferred<Unit>()
    private val failures = mutableMapOf<String, MetadataEditError>()

    private fun TestScope.editor(): BulkTagEditor {
        coEvery { metadataEditStateHolder.saveMetadata(any(), any()) } coAnswers {
            mayWrite.await()
            val song = firstArg<Song>()
            val error = failures[song.id]
            if (error == null) {
                MetadataEditStateHolder.MetadataEditResult(success = true, updatedSong = song.copy(genre = "Rock"))
            } else {
                MetadataEditStateHolder.MetadataEditResult(success = false, error = error)
            }
        }
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = object : DispatcherProvider {
            override val main: CoroutineDispatcher = dispatcher
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
        }
        return BulkTagEditor(
            metadataEditStateHolder, { mockk(relaxed = true) }, dispatchers, appScope = CoroutineScope(dispatcher)
        )
    }

    @Test
    fun `it counts the songs and returns the edited ones`() = runTest {
        val editor = editor()
        failures["2"] = MetadataEditError.LIBRARY_OUTDATED
        var result: BulkTagEditResult? = null

        val edit = launch { editor.edit(changes, prepare = { songs }, onFinished = { result = it }) }
        runCurrent()
        assertThat(editor.progress.value).isEqualTo(BulkTagEditProgress(current = 1, total = 3))

        mayWrite.complete(Unit)
        edit.join()

        assertThat(result?.edited?.map { it.before.id to it.after.genre }).containsExactly("1" to "Rock", "3" to "Rock")
        assertThat(result?.isLibraryOutdated).isTrue()
        assertThat(editor.progress.value).isNull()
    }

    @Test
    fun `a second edit is turned away while one waits for access or writes`() = runTest {
        val editor = editor()
        val mayPrepare = CompletableDeferred<Unit>()
        val edit = launch {
            editor.edit(changes, prepare = { mayPrepare.await(); songs }, onFinished = {})
        }
        runCurrent()
        suspend fun isAccepted() = editor.edit(changes, prepare = { null }, onFinished = {})

        assertThat(isAccepted()).isFalse()
        mayPrepare.complete(Unit)
        runCurrent()
        assertThat(isAccepted()).isFalse()

        mayWrite.complete(Unit)
        edit.join()
        assertThat(isAccepted()).isTrue()
        // Calling an edit off makes room for the next one, too.
        assertThat(isAccepted()).isTrue()
    }

    @Test
    fun `closing the screen before access is given calls the edit off`() = runTest {
        val editor = editor()
        val screen = launch {
            editor.edit(changes, prepare = { CompletableDeferred<List<Song>>().await() }, onFinished = {})
        }
        runCurrent()

        screen.cancelAndJoin()

        assertThat(editor.edit(changes, prepare = { null }, onFinished = {})).isTrue()
    }
}
