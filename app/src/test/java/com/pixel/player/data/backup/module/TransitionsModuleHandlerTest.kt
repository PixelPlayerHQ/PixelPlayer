package com.pixel.player.data.backup.module

import android.content.Context
import com.google.gson.GsonBuilder
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongSummary
import com.pixel.player.data.database.TransitionDao
import com.pixel.player.data.database.TransitionRuleEntity
import com.pixel.player.data.model.TransitionSettings
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class TransitionsModuleHandlerTest {
    @TempDir lateinit var filesDir: File

    private val gson = GsonBuilder().serializeNulls().create()
    private val sourceDao = mockk<MusicDao> { coEvery { getRemovedSongSummaries() } returns emptyList() }
    private val targetDao = mockk<MusicDao>()
    private val transitions = mockk<TransitionDao>(relaxed = true)

    private val pendingStore = PendingRestoreStore(
        mockk<Context> { every { filesDir } answers { this@TransitionsModuleHandlerTest.filesDir } }
    )

    private fun handler(library: MusicDao) =
        TransitionsModuleHandler(transitions, BackupSongResolver(library), pendingStore, gson)

    private fun summary(id: Long, title: String) = SongSummary(id, title, "Artist", "Album", 200_000)

    @Test
    fun `rules follow their songs to another device's ids`() = runTest {
        // Backup device: songs 1, 2, 3.
        coEvery { sourceDao.getAllLocalSongSummaries() } returns listOf(summary(1, "One"), summary(2, "Two"), summary(3, "Three"))
        coEvery { transitions.getAllRulesOnce() } returns listOf(
            TransitionRuleEntity(10, "p", "1", "2", TransitionSettings(durationMs = 4000)),
            TransitionRuleEntity(11, "p", null, null, TransitionSettings()),
        )
        val payload = handler(sourceDao).export()

        // New device: same songs, different MediaStore ids, and id 1 now names another song.
        coEvery { targetDao.getAllLocalSongSummaries() } returns listOf(summary(1, "Other"), summary(41, "One"), summary(42, "Two"))
        val restored = slot<List<TransitionRuleEntity>>()
        coEvery { transitions.replaceAllRules(capture(restored)) } just Runs
        handler(targetDao).restore(payload)

        val pair = restored.captured.single { it.fromTrackId != null }
        assertEquals("41" to "42", pair.fromTrackId to pair.toTrackId)
        assertEquals(4000, pair.settings.durationMs)
        assertTrue(restored.captured.any { it.fromTrackId == null && it.toTrackId == null })
    }

    @Test
    fun `a legacy payload without metadata restores its ids unchanged`() = runTest {
        val legacy = """[{"id":3,"playlistId":"p","fromTrackId":"7","toTrackId":"8","settings":{"mode":"OVERLAP","durationMs":6000,"curveIn":"LINEAR","curveOut":"LINEAR"}}]"""
        val restored = slot<List<TransitionRuleEntity>>()
        coEvery { transitions.replaceAllRules(capture(restored)) } just Runs
        handler(targetDao).restore(legacy)
        assertEquals("7" to "8", restored.captured.single().let { it.fromTrackId to it.toTrackId })
        coVerify(exactly = 0) { targetDao.getAllLocalSongSummaries() }
    }

    @Test
    fun `a rule restored before the library scan applies once its songs are found`() = runTest {
        coEvery { sourceDao.getAllLocalSongSummaries() } returns listOf(summary(1, "One"), summary(2, "Two"))
        coEvery { transitions.getAllRulesOnce() } returns
            listOf(TransitionRuleEntity(10, "p", "1", "2", TransitionSettings(durationMs = 4000)))
        val payload = handler(sourceDao).export()

        coEvery { targetDao.getAllLocalSongSummaries() } returns emptyList()
        coEvery { transitions.getAllRulesOnce() } returns emptyList()
        handler(targetDao).restore(payload)
        // Under its backup ids the rule could end up on other songs.
        coVerify { transitions.replaceAllRules(emptyList()) }

        coEvery { targetDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        val added = slot<List<TransitionRuleEntity>>()
        coEvery { transitions.setRules(capture(added)) } just Runs
        handler(targetDao).applyPending(pendingStore)

        val rule = added.captured.single()
        assertEquals("41" to "42", rule.fromTrackId to rule.toTrackId)
        assertEquals(4000, rule.settings.durationMs)
    }
}
