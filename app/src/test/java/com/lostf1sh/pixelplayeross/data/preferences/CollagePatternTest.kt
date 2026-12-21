package com.lostf1sh.pixelplayeross.data.preferences

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

class CollagePatternTest {

    @Test
    fun `every pattern round trips through its storage key`() {
        CollagePattern.entries.forEach { pattern ->
            assertThat(CollagePattern.fromStorageKey(pattern.storageKey)).isEqualTo(pattern)
        }
    }

    @Test
    fun `storage keys and labels are unique`() {
        assertThat(CollagePattern.entries.map { it.storageKey }).containsNoDuplicates()
        assertThat(CollagePattern.entries.map { it.labelRes }).containsNoDuplicates()
    }

    @Test
    fun `classic keeps the original storage key so existing installs stay on it`() {
        assertThat(CollagePattern.fromStorageKey("cosmic_swirl")).isEqualTo(CollagePattern.CLASSIC)
    }

    @ParameterizedTest
    @CsvSource(
        "honeycomb_groove, SEESAW",
        "vinyl_stack, CASCADE",
        "pixel_mosaic, FLUX",
        "stardust_scatter, CONFETTI",
        "soft_orbit, ORBIT",
        "arrow_fanfare, PLAYGROUND",
        "sunny_bloom, PYRAMID",
        "pixel_cookie, COOKIE_GARDEN",
        "heart_garden, GALLERY",
    )
    fun `retired patterns move to the closest shape pattern`(legacyKey: String, expected: CollagePattern) {
        assertThat(CollagePattern.fromStorageKey(legacyKey)).isEqualTo(expected)
    }

    @Test
    fun `no retired key is still a storage key`() {
        val retired = listOf(
            "honeycomb_groove", "vinyl_stack", "pixel_mosaic", "stardust_scatter", "soft_orbit",
            "arrow_fanfare", "sunny_bloom", "pixel_cookie", "heart_garden",
        )

        assertThat(CollagePattern.entries.map { it.storageKey }).containsNoneIn(retired)
    }

    @Test
    fun `unknown or missing pattern falls back to classic`() {
        assertThat(CollagePattern.default).isEqualTo(CollagePattern.CLASSIC)
        assertThat(CollagePattern.fromStorageKey("not_a_pattern")).isEqualTo(CollagePattern.CLASSIC)
        assertThat(CollagePattern.fromStorageKey(null)).isEqualTo(CollagePattern.CLASSIC)
    }

    @Test
    fun `only classic is a fixed layout`() {
        assertThat(CollagePattern.entries.filterNot { it.isShapePattern }).containsExactly(CollagePattern.CLASSIC)
    }

    @Test
    fun `every motion round trips through its storage key`() {
        CollageMotion.entries.forEach { motion ->
            assertThat(CollageMotion.fromStorageKey(motion.storageKey)).isEqualTo(motion)
        }
        assertThat(CollageMotion.entries.map { it.storageKey }).containsNoDuplicates()
    }

    @Test
    fun `unknown or missing motion falls back to gentle`() {
        assertThat(CollageMotion.default).isEqualTo(CollageMotion.GENTLE)
        assertThat(CollageMotion.fromStorageKey("bouncy")).isEqualTo(CollageMotion.GENTLE)
        assertThat(CollageMotion.fromStorageKey(null)).isEqualTo(CollageMotion.GENTLE)
    }

    @Test
    fun `every spacing round trips through its storage key`() {
        CollageSpacing.entries.forEach { spacing ->
            assertThat(CollageSpacing.fromStorageKey(spacing.storageKey)).isEqualTo(spacing)
        }
        assertThat(CollageSpacing.entries.map { it.storageKey }).containsNoDuplicates()
    }

    @Test
    fun `unknown or missing spacing falls back to balanced`() {
        assertThat(CollageSpacing.default).isEqualTo(CollageSpacing.BALANCED)
        assertThat(CollageSpacing.fromStorageKey("cramped")).isEqualTo(CollageSpacing.BALANCED)
        assertThat(CollageSpacing.fromStorageKey(null)).isEqualTo(CollageSpacing.BALANCED)
    }

    @Test
    fun `spacing only ever shrinks shapes, more as the spacing widens`() {
        val scales = CollageSpacing.entries.map { it.shapeScale }

        assertThat(scales.first()).isEqualTo(1f)
        assertThat(scales).isInStrictOrder(compareByDescending<Float> { it })
    }
}
