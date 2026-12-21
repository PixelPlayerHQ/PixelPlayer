package com.lostf1sh.pixelplayeross.presentation.screens

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.worker.SyncProgress
import com.lostf1sh.pixelplayeross.data.worker.SyncProgress.SyncPhase
import org.junit.jupiter.api.Test

class LibraryStatusChipTest {

    @Test
    fun syncingWinsOverTheUpToDateConfirmation() {
        assertThat(resolveLibraryStatus(syncing = true, recentlyFinished = true)).isEqualTo(LibraryStatus.Syncing)
        assertThat(resolveLibraryStatus(syncing = false, recentlyFinished = true)).isEqualTo(LibraryStatus.UpToDate)
        assertThat(resolveLibraryStatus(syncing = false, recentlyFinished = false)).isEqualTo(LibraryStatus.Hidden)
    }

    @Test
    fun fileCountIsNamedOnlyWhileFilesAreScanned() {
        fun progress(phase: SyncPhase, total: Int) =
            SyncProgress(isRunning = true, currentCount = 10, totalCount = total, phase = phase)

        assertThat(scanningFileCount(progress(SyncPhase.PROCESSING_FILES, 230))).isEqualTo(230)
        assertThat(scanningFileCount(progress(SyncPhase.FETCHING_MEDIASTORE, 0))).isNull()
        assertThat(scanningFileCount(progress(SyncPhase.SCANNING_LRC, 230))).isNull()
        assertThat(scanningFileCount(progress(SyncPhase.SYNCING_CLOUD, 12))).isNull()
    }
}
