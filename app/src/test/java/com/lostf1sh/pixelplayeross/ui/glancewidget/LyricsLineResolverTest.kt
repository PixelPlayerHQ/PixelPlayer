package com.lostf1sh.pixelplayeross.ui.glancewidget

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.SyncedLine
import org.junit.jupiter.api.Test

class LyricsLineResolverTest {

    private val synced = Lyrics(
        synced = listOf(
            SyncedLine(time = 1_000, line = "First"),
            SyncedLine(time = 4_000, line = "  "),
            SyncedLine(time = 6_000, line = "Second"),
            SyncedLine(time = 9_000, line = "Third"),
        ),
        plain = listOf("ignored when synced"),
    )

    @Test
    fun `before the first line shows nothing yet and announces the first`() {
        val snapshot = LyricsLineResolver.snapshot(synced, positionMs = 500)

        assertThat(snapshot.lineIndex).isEqualTo(-1)
        assertThat(snapshot.current).isEmpty()
        assertThat(snapshot.next).isEqualTo("First")
        assertThat(snapshot.nextChangeAtMs).isEqualTo(1_000)
    }

    @Test
    fun `a line starts exactly at its timestamp`() {
        val snapshot = LyricsLineResolver.snapshot(synced, positionMs = 6_000)

        assertThat(snapshot.lineIndex).isEqualTo(2)
        assertThat(snapshot.current).isEqualTo("Second")
        assertThat(snapshot.next).isEqualTo("Third")
        assertThat(snapshot.nextChangeAtMs).isEqualTo(9_000)
    }

    @Test
    fun `next skips blank instrumental lines but the wake-up still lands on them`() {
        val snapshot = LyricsLineResolver.snapshot(synced, positionMs = 2_000)

        assertThat(snapshot.current).isEqualTo("First")
        assertThat(snapshot.next).isEqualTo("Second")
        assertThat(snapshot.nextChangeAtMs).isEqualTo(4_000)
    }

    @Test
    fun `the last line has nothing after it`() {
        val snapshot = LyricsLineResolver.snapshot(synced, positionMs = 60_000)

        assertThat(snapshot.current).isEqualTo("Third")
        assertThat(snapshot.next).isEmpty()
        assertThat(snapshot.nextChangeAtMs).isNull()
    }

    @Test
    fun `plain lyrics show their first two non-blank lines and never change`() {
        val plain = Lyrics(plain = listOf("", " Verse one ", "", "Verse two", "Verse three"))

        val snapshot = LyricsLineResolver.snapshot(plain, positionMs = 120_000)

        assertThat(snapshot.current).isEqualTo("Verse one")
        assertThat(snapshot.next).isEqualTo("Verse two")
        assertThat(snapshot.nextChangeAtMs).isNull()
        assertThat(snapshot.hasLyrics).isTrue()
    }

    @Test
    fun `missing or empty lyrics report none`() {
        assertThat(LyricsLineResolver.snapshot(null, 0).hasLyrics).isFalse()
        assertThat(LyricsLineResolver.snapshot(Lyrics(plain = listOf(" ")), 0).hasLyrics).isFalse()
    }
}
