package com.lostf1sh.pixelplayeross.data.navidrome.playback

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class NavidromeScrobbleQueueTest {

    @TempDir
    lateinit var dir: File

    private fun queue() = NavidromeScrobbleQueue { dir }

    @Test
    fun `flush sends plays oldest first with their original times`() = runTest {
        val queue = queue()
        queue.enqueue(ACCOUNT, PendingScrobble("b", timeMs = 2_000))
        queue.enqueue(ACCOUNT, PendingScrobble("c", timeMs = 3_000))
        queue.enqueue(ACCOUNT, PendingScrobble("a", timeMs = 1_000))
        val sent = mutableListOf<PendingScrobble>()

        queue.flush(ACCOUNT) { sent += it; ScrobbleSendOutcome.SENT }

        assertThat(sent).containsExactly(
            PendingScrobble("a", 1_000),
            PendingScrobble("b", 2_000),
            PendingScrobble("c", 3_000)
        ).inOrder()
        assertThat(queue.hasPending(ACCOUNT)).isFalse()
    }

    @Test
    fun `a play that has to wait keeps itself and everything after it`() = runTest {
        val queue = queue()
        queue.enqueue(ACCOUNT, PendingScrobble("a", 1_000))
        queue.enqueue(ACCOUNT, PendingScrobble("gone", 2_000))
        queue.enqueue(ACCOUNT, PendingScrobble("b", 3_000))
        queue.enqueue(ACCOUNT, PendingScrobble("c", 4_000))

        queue.flush(ACCOUNT) {
            when (it.songId) {
                "gone" -> ScrobbleSendOutcome.DROPPED
                "b" -> ScrobbleSendOutcome.RETRY_LATER
                else -> ScrobbleSendOutcome.SENT
            }
        }

        assertThat(queue.pending(ACCOUNT)).containsExactly(
            PendingScrobble("b", 3_000),
            PendingScrobble("c", 4_000)
        ).inOrder()
    }

    @Test
    fun `queued plays survive a restart and stay with their account`() = runTest {
        queue().enqueue(ACCOUNT, PendingScrobble("a", 1_000))
        queue().enqueue(OTHER_ACCOUNT, PendingScrobble("x", 5_000))

        val restarted = queue()

        assertThat(restarted.pending(ACCOUNT)).containsExactly(PendingScrobble("a", 1_000))
        assertThat(restarted.pending(OTHER_ACCOUNT)).containsExactly(PendingScrobble("x", 5_000))
    }

    private companion object {
        const val ACCOUNT = "https://music.example|alice"
        const val OTHER_ACCOUNT = "https://other.example|bob"
    }
}
