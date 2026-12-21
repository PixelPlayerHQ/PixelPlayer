package com.lostf1sh.pixelplayeross.presentation.components

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ChangelogReleaseSelectionTest {

    private val versions = listOf(
        ChangelogVersion("0.9.0", "2026-12-01", emptyList()),
        ChangelogVersion("0.8.0", "2026-11-01", emptyList()),
        ChangelogVersion("0.7.5-beta", "2026-06-13", emptyList()),
    )

    @Test
    fun `stable build shows its own release`() {
        assertThat(versions.releaseFor("0.8.0")?.version).isEqualTo("0.8.0")
    }

    @Test
    fun `alpha and PR builds show the release they are built from`() {
        assertThat(versions.releaseFor("0.9.0-alpha.12")?.version).isEqualTo("0.9.0")
        assertThat(versions.releaseFor("0.8.0-pr.118.abc1234")?.version).isEqualTo("0.8.0")
        assertThat(versions.releaseFor("0.8.0+build.5")?.version).isEqualTo("0.8.0")
    }

    @Test
    fun `an entry with a suffix is matched exactly before falling back to the base version`() {
        assertThat(versions.releaseFor("0.7.5-beta")?.version).isEqualTo("0.7.5-beta")
    }

    @Test
    fun `tag-style names and surrounding whitespace still match`() {
        assertThat(versions.releaseFor(" v0.9.0 ")?.version).isEqualTo("0.9.0")
    }

    @Test
    fun `a version without notes selects nothing`() {
        assertThat(versions.releaseFor("1.0.0")).isNull()
        assertThat(versions.releaseFor("1.0.0-alpha.1")).isNull()
        assertThat(versions.releaseFor("")).isNull()
    }

    @Test
    fun `base version match does not pick a shorter prefix`() {
        assertThat(versions.releaseFor("0.8.01")).isNull()
        assertThat(versions.releaseFor("10.8.0")).isNull()
    }
}
