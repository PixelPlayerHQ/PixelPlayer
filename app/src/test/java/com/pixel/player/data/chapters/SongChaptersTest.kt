package com.pixel.player.data.chapters

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SongChaptersTest {

    private val chapters = SongChapters(
        mediaId = "book",
        chapters = listOf(SongChapter(0, "One"), SongChapter(60_000, "Two"), SongChapter(120_000, "Three")),
        currentIndex = 0,
        areSkipped = true
    )

    private val restartsAfterThreeSeconds = { playedMs: Long -> playedMs > 3_000L }
    private val neverRestarts = { _: Long -> false }

    @Test
    fun `next goes to the following chapter and leaves the song from the last one`() {
        assertThat(chapters.nextStartMs(0)).isEqualTo(60_000L)
        assertThat(chapters.nextStartMs(59_000)).isEqualTo(60_000L)
        assertThat(chapters.nextStartMs(60_000)).isEqualTo(120_000L)
        assertThat(chapters.nextStartMs(120_000)).isNull()
        assertThat(chapters.nextStartMs(500_000)).isNull()
    }

    @Test
    fun `next right after a jump that landed a moment early does not go to the same chapter again`() {
        assertThat(chapters.nextStartMs(59_990)).isEqualTo(120_000L)
    }

    @Test
    fun `previous starts the chapter over first and then goes back`() {
        assertThat(chapters.previousStartMs(70_000, restartsAfterThreeSeconds)).isEqualTo(60_000L)
        assertThat(chapters.previousStartMs(62_000, restartsAfterThreeSeconds)).isEqualTo(0L)
        assertThat(chapters.previousStartMs(60_000, restartsAfterThreeSeconds)).isEqualTo(0L)
    }

    @Test
    fun `previous never starts the chapter over when the setting says to go straight back`() {
        assertThat(chapters.previousStartMs(119_000, neverRestarts)).isEqualTo(0L)
        assertThat(chapters.previousStartMs(170_000, neverRestarts)).isEqualTo(60_000L)
    }

    @Test
    fun `previous at the first chapter leaves the song`() {
        assertThat(chapters.previousStartMs(2_000, restartsAfterThreeSeconds)).isNull()
        assertThat(chapters.previousStartMs(40_000, neverRestarts)).isNull()
        assertThat(chapters.previousStartMs(40_000, restartsAfterThreeSeconds)).isEqualTo(0L)
    }

    @Test
    fun `an intro before the first chapter leads into it and back out of the song`() {
        val withIntro = chapters.copy(chapters = chapters.chapters.drop(1), currentIndex = -1)

        assertThat(withIntro.current).isNull()
        assertThat(withIntro.hasNext).isTrue()
        assertThat(withIntro.nextStartMs(10_000)).isEqualTo(60_000L)
        assertThat(withIntro.previousStartMs(10_000, restartsAfterThreeSeconds)).isNull()
        assertThat(withIntro.previousStartMs(61_000, restartsAfterThreeSeconds)).isNull()
    }

    @Test
    fun `next and previous ignore chapters while they are not skipped`() {
        val off = chapters.copy(areSkipped = false)

        assertThat(off.hasNext).isFalse()
        assertThat(off.nextStartMs(0)).isNull()
        assertThat(off.previousStartMs(70_000, restartsAfterThreeSeconds)).isNull()
        assertThat(off.chapterAt(70_000)?.title).isEqualTo("Two")
    }

    @Test
    fun `chapters are put in order and those outside the song are dropped`() {
        val found = listOf(
            SongChapter(90_000, "C"),
            SongChapter(-1, "negative"),
            SongChapter(0, " A "),
            SongChapter(200_000, "after the end"),
            SongChapter(30_000, ""),
            SongChapter(30_000, "B")
        )

        assertThat(usableChapters(found, durationMs = 180_000)).containsExactly(
            SongChapter(0, "A"), SongChapter(30_000, "B"), SongChapter(90_000, "C")
        ).inOrder()
        assertThat(usableChapters(found, durationMs = 0).last().title).isEqualTo("after the end")
    }

    @Test
    fun `a single chapter divides nothing`() {
        assertThat(usableChapters(listOf(SongChapter(0, "All")), durationMs = 0)).isEmpty()
        assertThat(usableChapters(listOf(SongChapter(0, "All"), SongChapter(0, "Again")), durationMs = 0)).isEmpty()
    }

    @Test
    fun `broken files cannot grow the list or the names without limit`() {
        val found = List(5_000) { SongChapter(it * 100L, "x".repeat(10_000)) }

        val usable = usableChapters(found, durationMs = 0)

        assertThat(usable).hasSize(MAX_CHAPTERS)
        assertThat(usable.first().title).hasLength(200)
    }
}
