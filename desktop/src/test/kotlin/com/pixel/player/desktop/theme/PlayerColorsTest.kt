package com.pixel.player.desktop.theme

import androidx.compose.ui.graphics.toArgb
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** The design was drawn with these colours, one per role in the order of [ColorRole]. */
class PlayerColorsTest {
    @Test
    fun `Chandelier, whose seed is also the default`() {
        assertRoles(
            0xFFB5B0F2.toInt(), isDark = true,
            "1c1b23 111016 2a2931 312f38 f0ecf4 c8c5d0 a7a4af 393841 c5c0ff 2d2960 fac6de 472538 " +
            "444078 e3dfff 39374b 232234 322e64 1b1a2c eae5ff c7c4dc 323044 c5c0ff fac6de",
        )
        assertRoles(
            0xFFB5B0F2.toInt(), isDark = false,
            "f0ecf7 fffbff e5e1ec fcf8ff 1c1b20 4c4a53 616069 dcd8e3 5c5891 ffffff 7b5267 ffffff " +
            "e3dfff 2d2960 eae5ff f6f2ff dad6ff f9f5ff 242057 59576c e4dff9 524e87 7b5267",
        )
    }

    @Test
    fun `'Bout It`() {
        assertRoles(
            0xFF75A6C6.toInt(), isDark = true,
            "161c21 0d1115 242b30 2b3136 ebeef3 c1c7ce a0a7ad 333a3f 92cef5 00344b dacef7 332c4b " +
            "004c6b c6e7ff 2a3b47 132631 003951 0a1d28 d2ecff b6c9d8 233540 92cef5 dacef7",
        )
        assertRoles(
            0xFF75A6C6.toInt(), isDark = false,
            "e8eff5 fbfcff dde3ea f5faff 181c1f 454c52 5b6267 d4dbe1 206487 ffffff 62597c ffffff " +
            "c6e7ff 00344b d7ebfa eaf5ff b3e0ff f0f7ff 002b3f 4a5c69 d2e5f4 105b7d 62597c",
        )
    }

    @Test
    fun `a grey cover keeps grey surfaces and gets the default colours for its controls`() {
        val controls = listOf(
            ColorRole.Primary, ColorRole.OnPrimary, ColorRole.Accent, ColorRole.OnAccent, ColorRole.Tonal, ColorRole.OnTonal,
            ColorRole.StageAlt, ColorRole.StageAccent,
        )
        for (isDark in listOf(true, false)) {
            val grey = PlayerColors.of(ColorSeed(0xFF5A5A5C.toInt()), isDark)
            val default = PlayerColors.of(ColorSeed.Default, isDark)
            for (role in ColorRole.entries) {
                if (role in controls) {
                    assertThat(grey[role]).isEqualTo(default[role])
                } else {
                    val channels = grey[role].run { listOf(red, green, blue) }
                    assertThat(channels.max() - channels.min()).isLessThan(0.05f)
                }
            }
        }
    }

    private fun assertRoles(seed: Int, isDark: Boolean, expected: String) {
        val colors = PlayerColors.of(ColorSeed(seed), isDark)
        assertThat(ColorRole.entries.map { "$it %06x".format(colors[it].toArgb() and 0xFFFFFF) })
            .isEqualTo(expected.split(' ').mapIndexed { index, hex -> "${ColorRole.entries[index]} $hex" })
    }
}
