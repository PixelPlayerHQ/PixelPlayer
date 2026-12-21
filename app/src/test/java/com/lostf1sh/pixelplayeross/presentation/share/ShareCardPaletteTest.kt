package com.lostf1sh.pixelplayeross.presentation.share

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ShareCardPaletteTest {

    @Test
    fun `fallbackSeedColor handles Int MIN_VALUE hashCode without throwing`() {
        val minHashKey = "polygenelubricants"
        assertThat(minHashKey.hashCode()).isEqualTo(Int.MIN_VALUE)

        val color = fallbackSeedColor(minHashKey)

        assertThat(color.alpha).isEqualTo(1f)
        assertThat(color.red).isAtLeast(0f)
        assertThat(color.red).isAtMost(1f)
        assertThat(color.green).isAtLeast(0f)
        assertThat(color.green).isAtMost(1f)
        assertThat(color.blue).isAtLeast(0f)
        assertThat(color.blue).isAtMost(1f)
    }

    @Test
    fun `fallbackSeedColor is deterministic for the same key`() {
        assertThat(fallbackSeedColor("Song — Artist")).isEqualTo(fallbackSeedColor("Song — Artist"))
    }
}
