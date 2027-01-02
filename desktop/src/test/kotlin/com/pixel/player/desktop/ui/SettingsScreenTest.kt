package com.pixel.player.desktop.ui

import androidx.compose.ui.input.key.Key
import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.player.ReplayGainMode
import com.pixel.player.desktop.preview.Stage
import com.pixel.player.desktop.ui.settings.License
import org.junit.jupiter.api.Test

/** The settings at 1280 x 820 without the side panel: the appearance and the playback at the left. */
class SettingsScreenTest {

    private fun stage(test: Stage.() -> Unit) = Stage(1280, 820, isDark = true).use {
        it.app.settings.update { copy(panel = null) }
        it.settle()
        it.press(Key.Comma, isMeta = true)
        it.settle()
        it.test()
    }

    @Test
    fun `every choice applies at once and stays where it was made`() = stage {
        assertThat(app.navigator.current.screen).isEqualTo(Screen.Settings)
        click(589, 215)
        assertThat(app.settings.value.appearance).isEqualTo(Appearance.Light)
        click(688, 271)
        assertThat(app.settings.value.hasAlbumColors).isFalse()
        click(1200, 420)
        assertThat(app.settings.value.searchesLyrics).isTrue()
        click(688, 498)
        assertThat(player.settings.value.replayGain).isEqualTo(ReplayGainMode.Off)
        // The end of the crossfade slider.
        click(668, 442)
        assertThat(player.settings.value.crossfadeMs).isEqualTo(12_000)
        assertThat(app.navigator.current.screen).isEqualTo(Screen.Settings)
    }

    @Test
    fun `motion follows the system until a person decides`() = stage {
        app.isSystemMotionReduced = true
        assertThat(app.isMotionReduced).isTrue()
        app.settings.update { copy(motion = MotionChoice.Full) }
        assertThat(app.isMotionReduced).isFalse()
        app.isSystemMotionReduced = false
        app.settings.update { copy(motion = MotionChoice.Reduced) }
        assertThat(app.isMotionReduced).isTrue()
    }

    @Test
    fun `the text of every licence is in the app`() {
        for (license in License.entries) assertThat(license.paragraphs().size).isGreaterThan(3)
    }
}
