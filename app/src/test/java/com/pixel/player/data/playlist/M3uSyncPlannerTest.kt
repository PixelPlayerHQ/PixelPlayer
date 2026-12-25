package com.pixel.player.data.playlist

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class M3uSyncPlannerTest {

    private val checkpoint = M3uSyncCheckpoint(appHash = "old-app", fileHash = "old-file", playlistHash = "old-list")
    private val unchangedApp = M3uAppSide(contentHash = "old-app", playlistHash = "old-list")
    private val changedApp = M3uAppSide(contentHash = "new-app", playlistHash = "new-list")
    private val unchangedFile = M3uFileSide("old-file")
    private val changedFile = M3uFileSide("new-file")

    private fun conflict(reason: M3uConflictReason) = M3uSyncStep.Conflict(reason)

    @Test
    fun `new app playlist exports and new file imports`() {
        assertThat(M3uSyncPlanner.decide(changedApp, file = null, checkpoint = null)).isEqualTo(M3uSyncStep.Export)
        assertThat(M3uSyncPlanner.decide(app = null, changedFile, checkpoint = null)).isEqualTo(M3uSyncStep.Import)
    }

    @Test
    fun `only changed side wins after checkpoint`() {
        assertThat(M3uSyncPlanner.decide(changedApp, unchangedFile, checkpoint)).isEqualTo(M3uSyncStep.Export)
        assertThat(M3uSyncPlanner.decide(unchangedApp, changedFile, checkpoint)).isEqualTo(M3uSyncStep.Import)
        assertThat(M3uSyncPlanner.decide(unchangedApp, unchangedFile, checkpoint)).isEqualTo(M3uSyncStep.Keep)
    }

    @Test
    fun `simultaneous changes never overwrite either side`() {
        assertThat(M3uSyncPlanner.decide(changedApp, changedFile, checkpoint))
            .isEqualTo(conflict(M3uConflictReason.BOTH_CHANGED))
    }

    @Test
    fun `matching simultaneous changes converge without a false conflict`() {
        val sameContent = M3uFileSide(changedApp.contentHash)
        val sameSongsWrittenDifferently = changedFile.copy(saysTheSame = true)

        assertThat(M3uSyncPlanner.decide(changedApp, sameContent, checkpoint)).isEqualTo(M3uSyncStep.Keep)
        assertThat(M3uSyncPlanner.decide(changedApp, sameSongsWrittenDifferently, checkpoint)).isEqualTo(M3uSyncStep.Keep)
    }

    @Test
    fun `first link with different existing content is a conflict`() {
        assertThat(M3uSyncPlanner.decide(changedApp, changedFile, checkpoint = null))
            .isEqualTo(conflict(M3uConflictReason.BOTH_CHANGED))
        assertThat(M3uSyncPlanner.decide(changedApp, M3uFileSide(changedApp.contentHash), checkpoint = null))
            .isEqualTo(M3uSyncStep.Keep)
    }

    @Test
    fun `a changed file with entries that match no song is not imported`() {
        val unmatchedFile = changedFile.copy(isFullyMatched = false)

        assertThat(M3uSyncPlanner.decide(unchangedApp, unmatchedFile, checkpoint))
            .isEqualTo(conflict(M3uConflictReason.UNMATCHED_ENTRIES))
        assertThat(M3uSyncPlanner.decide(app = null, unmatchedFile, checkpoint = null))
            .isEqualTo(conflict(M3uConflictReason.UNMATCHED_ENTRIES))
    }
}
