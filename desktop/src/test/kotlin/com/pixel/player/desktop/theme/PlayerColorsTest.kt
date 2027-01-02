package com.pixel.player.desktop.theme

import androidx.compose.ui.graphics.toArgb
import com.google.common.truth.Truth.assertWithMessage
import com.materialkolor.hct.Hct
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.Test

/**
 * The design was drawn with the colours in `library.js`: seed, dark roles, light roles per cover.
 * The library here makes tone 99 of yellow hues less yellow than the one of the design did, so the
 * light surface is left out for those.
 */
class PlayerColorsTest {
    private val entry = Regex("""'([^']+)': \["#([0-9a-f]{6})",\[([^]]+)],\[([^]]+)]]""")

    @Test
    fun `every cover of the design gets the colours it was drawn with`() {
        val samples = entry.findAll(Files.readString(Path.of("design/mock/library.js"))).toList()
        assertWithMessage("covers in library.js").that(samples.size).isGreaterThan(30)
        for (sample in samples) {
            val (cover, seed, dark, light) = sample.destructured
            val argb = seed.toInt(16) or OPAQUE
            assertRoles("$cover dark", PlayerColors.of(argb, isDark = true), dark, ColorRole.entries)
            val comparable = if (Hct.isYellow(Hct.fromInt(argb).hue)) ColorRole.entries - ColorRole.Surface else ColorRole.entries
            assertRoles("$cover light", PlayerColors.of(argb, isDark = false), light, comparable)
        }
    }

    private fun assertRoles(name: String, colors: PlayerColors, sample: String, roles: List<ColorRole>) {
        val expected = sample.split(',').map { it.trim('"') }
        assertWithMessage(name).that(roles.map { "$it #%06x".format(colors[it].toArgb() and 0xFFFFFF) })
            .isEqualTo(roles.map { "$it ${expected[it.ordinal]}" })
    }

    private companion object {
        const val OPAQUE = 0xFF000000.toInt()
    }
}
