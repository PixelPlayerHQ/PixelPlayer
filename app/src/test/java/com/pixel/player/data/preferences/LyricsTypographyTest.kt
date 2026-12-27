package com.pixel.player.data.preferences

import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LyricsTypographyTest {

    private val upcomingKeys = LyricsTypography.UPCOMING_KEYS
    private val currentKeys = LyricsTypography.CURRENT_KEYS

    @Test
    fun `nothing stored keeps the look the lyrics always had`() {
        assertEquals(LyricsTypography(), LyricsTypography.from(emptyPreferences()))
        assertTrue(LyricsTypography.from(emptyPreferences()).isPlain)
    }

    @Test
    fun `every choice comes back as it was stored`() {
        LyricsFont.entries.forEach { font ->
            val typography = LyricsTypography(
                upcoming = LyricsLineLook(font = font, weight = 300),
                current = LyricsLineLook(
                    font = font,
                    weight = 900,
                    effect = LyricsTextEffect.OUTLINE,
                    outlineStrength = 4.5f
                ),
                currentExtraSizeSp = 7f
            )
            val preferences = mutablePreferencesOf().also(typography::writeTo)

            assertEquals(typography, LyricsTypography.from(preferences))
        }
    }

    @Test
    fun `going back to the automatic weight removes the stored one`() {
        val preferences = mutablePreferencesOf()
        LyricsTypography(current = LyricsLineLook(weight = 800)).writeTo(preferences)

        LyricsTypography().writeTo(preferences)

        assertEquals(LyricsTypography(), LyricsTypography.from(preferences))
    }

    @Test
    fun `unknown values fall back without touching the valid ones`() {
        val preferences = mutablePreferencesOf(
            upcomingKeys.font to "comic",
            upcomingKeys.weight to 450,
            upcomingKeys.effect to "neon",
            upcomingKeys.outlineStrength to Float.NaN,
            currentKeys.font to "wide",
            currentKeys.weight to 600,
            LyricsTypography.CURRENT_EXTRA_SIZE_KEY to Float.NaN
        )

        val typography = LyricsTypography.from(preferences)

        assertEquals(LyricsLineLook(), typography.upcoming)
        assertEquals(LyricsLineLook(font = LyricsFont.WIDE, weight = 600), typography.current)
        assertEquals(0f, typography.currentExtraSizeSp)
    }

    @Test
    fun `sizes and strengths outside their range are limited to it`() {
        val tooLarge = LyricsTypography.from(
            mutablePreferencesOf(
                currentKeys.outlineStrength to 90f,
                LyricsTypography.CURRENT_EXTRA_SIZE_KEY to 200f
            )
        )
        assertEquals(LyricsLineLook.MAX_OUTLINE_STRENGTH, tooLarge.current.outlineStrength)
        assertEquals(LyricsTypography.MAX_EXTRA_SIZE_SP, tooLarge.currentExtraSizeSp)

        val tooSmall = LyricsTypography.from(
            mutablePreferencesOf(
                currentKeys.outlineStrength to -1f,
                LyricsTypography.CURRENT_EXTRA_SIZE_KEY to -5f
            )
        )
        assertEquals(LyricsLineLook.MIN_OUTLINE_STRENGTH, tooSmall.current.outlineStrength)
        assertEquals(0f, tooSmall.currentExtraSizeSp)
    }

    @Test
    fun `an outline strength without an outline changes nothing on screen`() {
        assertTrue(LyricsTypography(upcoming = LyricsLineLook(outlineStrength = 5f)).isPlain)
        assertFalse(LyricsTypography(upcoming = LyricsLineLook(effect = LyricsTextEffect.OUTLINE)).isPlain)
        assertFalse(LyricsTypography(currentExtraSizeSp = 1f).isPlain)
    }
}
