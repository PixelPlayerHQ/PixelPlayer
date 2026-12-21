package com.lostf1sh.pixelplayeross.utils

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.SyncedLine
import org.junit.jupiter.api.Test

class JapaneseRomanizationRefreshTest {

    @Test
    fun `only Japanese lines without a reading are filled in`() {
        val lines = listOf(
            SyncedLine(time = 0, line = "君の歌"),
            SyncedLine(time = 1, line = "夜空", translation = "night sky"),
            SyncedLine(time = 2, line = "さくら", romanization = "Sakura"),
            SyncedLine(time = 3, line = "Hello"),
        )
        val lyrics = Lyrics(synced = lines, plain = listOf("君の歌", "夜空\nnight sky", "さくら\nSakura", "Hello"))

        val filled = LyricsUtils.fillJapaneseRomanization(lyrics) { "<$it>" }

        assertThat(filled.synced!!.map { it.romanization }).containsExactly("<君の歌>", "<夜空>", "Sakura", null).inOrder()
        assertThat(filled.plain)
            .containsExactly("君の歌\n<君の歌>", "夜空\n<夜空>\nnight sky", "さくら\nSakura", "Hello").inOrder()
        assertThat(LyricsUtils.fillJapaneseRomanization(filled) { "other" }).isSameInstanceAs(filled)
    }

    @Test
    fun `Chinese lyrics and lines that still have no reading stay the same instance`() {
        val chinese = Lyrics(synced = listOf(SyncedLine(time = 0, line = "夜空")))
        assertThat(LyricsUtils.fillJapaneseRomanization(chinese) { "x" }).isSameInstanceAs(chinese)

        val japanese = Lyrics(synced = listOf(SyncedLine(time = 0, line = "君の歌")))
        assertThat(LyricsUtils.fillJapaneseRomanization(japanese) { null }).isSameInstanceAs(japanese)
    }

    @Test
    fun `the dictionary is not fetched on a metered network or right after a failure`() {
        var metered = true
        var networkChecks = 0
        fun mayStart(nowMs: Long) = OnDemandIpadicTokenizer.mayStartDownload(nowMs) { networkChecks++; metered }
        OnDemandIpadicTokenizer.postponeDownload(-OnDemandIpadicTokenizer.RETRY_AFTER_FAILURE_MS)

        // Every line of a song asks; the network is looked at once.
        repeat(50) { assertThat(mayStart(0L)).isFalse() }
        assertThat(networkChecks).isEqualTo(1)

        metered = false
        val later = OnDemandIpadicTokenizer.RECHECK_NETWORK_MS
        assertThat(mayStart(later)).isTrue()

        OnDemandIpadicTokenizer.postponeDownload(later)
        assertThat(mayStart(later + OnDemandIpadicTokenizer.RETRY_AFTER_FAILURE_MS - 1)).isFalse()
        assertThat(mayStart(later + OnDemandIpadicTokenizer.RETRY_AFTER_FAILURE_MS)).isTrue()
    }
}
