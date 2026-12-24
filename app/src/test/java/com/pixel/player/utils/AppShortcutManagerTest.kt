package com.pixel.player.utils

import android.content.Context
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import com.google.common.truth.Truth.assertThat
import com.pixel.player.R
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class AppShortcutManagerTest {

    private val published = slot<ShortcutInfoCompat>()
    private val context = mockk<Context>(relaxed = true) {
        every { getString(R.string.shortcut_playlist_short) } returns "Playlist"
    }

    @BeforeEach
    fun setUp() {
        mockkStatic(ShortcutManagerCompat::class)
        every { ShortcutManagerCompat.removeDynamicShortcuts(any(), any()) } just Runs
        every { ShortcutManagerCompat.pushDynamicShortcut(any(), capture(published)) } returns true
    }

    @AfterEach
    fun tearDown() = unmockkStatic(ShortcutManagerCompat::class)

    @Test
    fun `a playlist without a name still gets a shortcut with a label`() {
        AppShortcutManager(context, mockk(relaxed = true)).updateLastPlaylistShortcut("p", " ")

        verify(timeout = 5_000) { ShortcutManagerCompat.pushDynamicShortcut(any(), any()) }
        assertThat(published.captured.shortLabel.toString()).isEqualTo("Playlist")
        assertThat(published.captured.longLabel.toString()).isEqualTo("Playlist")
    }
}
