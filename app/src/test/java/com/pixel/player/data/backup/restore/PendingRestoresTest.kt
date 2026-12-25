package com.pixel.player.data.backup.restore

import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.module.BackupModuleHandler
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.worker.SyncManager
import com.pixel.player.data.worker.SyncProgress
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class PendingRestoresTest {

    @TempDir
    lateinit var filesDir: File

    private val songCount = MutableStateFlow(0)
    private val syncProgress = MutableStateFlow(SyncProgress())
    private val applied = Channel<BackupSection>(Channel.UNLIMITED)
    private var failure: Exception? = null

    private val store by lazy { PendingRestoreStore(mockk { every { this@mockk.filesDir } returns this@PendingRestoresTest.filesDir }) }

    private fun handler(section: BackupSection) = mockk<BackupModuleHandler> {
        coEvery { applyPending(any()) } coAnswers {
            applied.send(section)
            failure?.let { throw it }
        }
    }

    private fun pendingRestores(scope: CoroutineScope) = PendingRestores(
        store = store,
        handlers = listOf(BackupSection.FAVORITES, BackupSection.LYRICS).associateWith(::handler),
        musicDao = mockk<MusicDao> { every { getSongCount() } returns songCount },
        syncManager = { mockk<SyncManager> { every { this@mockk.syncProgress } returns this@PendingRestoresTest.syncProgress } },
        appScope = scope
    )

    @BeforeEach
    fun setUp() = runTest {
        store.replace(BackupSection.FAVORITES) { out -> out.write("[]"); true }
    }

    @Test
    fun `waiting records are applied at the start and again once a scan has added songs`() = runTest {
        val pendingRestores = pendingRestores(backgroundScope)

        pendingRestores.start()
        // Only the section that has something waiting.
        assertTrue(applied.receive() == BackupSection.FAVORITES)

        syncProgress.value = SyncProgress(isRunning = true)
        runCurrent()
        songCount.value = 40
        runCurrent()
        assertTrue(applied.tryReceive().isFailure)

        syncProgress.value = SyncProgress(isRunning = false, isCompleted = true)
        assertTrue(applied.receive() == BackupSection.FAVORITES)
    }

    @Test
    fun `a sync that leaves the number of songs as it was still has them applied`() = runTest {
        songCount.value = 40
        pendingRestores(backgroundScope).start()
        applied.receive()

        // One song is gone and another is new.
        syncProgress.value = SyncProgress(isRunning = true)
        runCurrent()
        songCount.value = 39
        runCurrent()
        songCount.value = 40
        runCurrent()
        assertTrue(applied.tryReceive().isFailure)

        syncProgress.value = SyncProgress(isRunning = false, isCompleted = true)
        assertTrue(applied.receive() == BackupSection.FAVORITES)
    }

    @Test
    fun `records that failed to apply stay and are tried again`() = runTest {
        failure = IllegalStateException("database is locked")
        val pendingRestores = pendingRestores(backgroundScope)

        pendingRestores.start()
        applied.receive()
        songCount.value = 1
        applied.receive()

        assertTrue(store.waitingFor(BackupSection.FAVORITES).isNotEmpty())
    }

    @Test
    fun `nothing is applied during a restore`() = runTest {
        val pendingRestores = pendingRestores(backgroundScope)
        val finishRestore = CompletableDeferred<Unit>()
        val restoring = CompletableDeferred<Unit>()
        launch {
            pendingRestores.pausedDuring {
                restoring.complete(Unit)
                finishRestore.await()
                store.clear(BackupSection.FAVORITES)
                store.replace(BackupSection.LYRICS) { out -> out.write("[]"); true }
            }
        }
        restoring.await()

        pendingRestores.start()
        runCurrent()
        finishRestore.complete(Unit)

        // The pass that had to wait sees what the restore left, not what was there before.
        assertTrue(applied.receive() == BackupSection.LYRICS)
        assertTrue(applied.tryReceive().isFailure)
    }
}
