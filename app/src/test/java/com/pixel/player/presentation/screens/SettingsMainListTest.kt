package com.pixel.player.presentation.screens

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.pixel.player.presentation.model.SettingsCategory
import com.pixel.player.presentation.navigation.Screen
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class SettingsMainListTest {

    private val firstShape =
        RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
    private val middleShape = RoundedCornerShape(4.dp)
    private val lastShape =
        RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 24.dp, bottomEnd = 24.dp)

    @Test
    fun `main list ends with updates followed by about`() {
        assertEquals(MainSettingsEntry.Category(SettingsCategory.ABOUT), mainSettingsEntries.last())
        assertEquals(MainSettingsEntry.Destination.UPDATES, mainSettingsEntries[mainSettingsEntries.lastIndex - 1])
    }

    @Test
    fun `main list shows every category and destination exactly once`() {
        val expected = SettingsCategory.entries.map { MainSettingsEntry.Category(it) } +
            MainSettingsEntry.Destination.entries

        assertEquals(expected.size, mainSettingsEntries.size)
        assertEquals(expected.toSet(), mainSettingsEntries.toSet())
    }

    @Test
    fun `lyrics row sits directly below playback`() {
        val playbackIndex = mainSettingsEntries.indexOf(MainSettingsEntry.Category(SettingsCategory.PLAYBACK))

        assertEquals(MainSettingsEntry.Destination.LYRICS, mainSettingsEntries[playbackIndex + 1])
    }

    @Test
    fun `equalizer appears with playback and lyrics in the main list`() {
        val lyricsIndex = mainSettingsEntries.indexOf(MainSettingsEntry.Destination.LYRICS)

        assertEquals(MainSettingsEntry.Category(SettingsCategory.EQUALIZER), mainSettingsEntries[lyricsIndex + 1])
    }

    @Test
    fun `only the last row of the main list gets rounded bottom corners`() {
        val count = mainSettingsEntries.size

        assertEquals(firstShape, settingsGroupItemShape(0, count))
        for (index in 1 until count - 1) {
            assertEquals(middleShape, settingsGroupItemShape(index, count), "row $index: ${mainSettingsEntries[index]}")
        }
        assertEquals(lastShape, settingsGroupItemShape(count - 1, count))
    }

    @Test
    fun `group shape rounds only the outer corners of the group`() {
        assertEquals(RoundedCornerShape(24.dp), settingsGroupItemShape(0, 1))
        assertEquals(firstShape, settingsGroupItemShape(0, 2))
        assertEquals(lastShape, settingsGroupItemShape(1, 2))
        assertEquals(firstShape, settingsGroupItemShape(0, 3))
        assertEquals(middleShape, settingsGroupItemShape(1, 3))
        assertEquals(lastShape, settingsGroupItemShape(2, 3))
    }

    @Test
    fun `group shapes are shared instances`() {
        assertSame(settingsGroupItemShape(1, 5), settingsGroupItemShape(3, 5))
    }

    @Test
    fun `rows open their own screens`() {
        assertEquals(
            Screen.SettingsCategory.createRoute("library"),
            MainSettingsEntry.Category(SettingsCategory.LIBRARY).route
        )
        assertEquals(Screen.Equalizer.createRoute(), MainSettingsEntry.Category(SettingsCategory.EQUALIZER).route)
        assertEquals(
            Screen.DeviceCapabilities.createRoute(),
            MainSettingsEntry.Category(SettingsCategory.DEVICE_CAPABILITIES).route
        )
        assertEquals(Screen.About.route, MainSettingsEntry.Category(SettingsCategory.ABOUT).route)
        assertEquals(Screen.LyricsSettings.createRoute(), MainSettingsEntry.Destination.LYRICS.route)
        assertEquals(Screen.CloudDownloads.createRoute(), MainSettingsEntry.Destination.DOWNLOADS.route)
        assertEquals(Screen.Accounts.createRoute(), MainSettingsEntry.Destination.ACCOUNTS.route)
        assertEquals(Screen.Updates.route, MainSettingsEntry.Destination.UPDATES.route)
    }
}
