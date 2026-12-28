package com.pixel.player.presentation.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.presentation.model.SettingsCategory
import com.pixel.player.presentation.navigation.Screen

/**
 * The colors of a settings row's icon: the circle paired with the icon on it. They are fixed, so
 * a row is recognised by its color in every color scheme.
 */
internal enum class SettingsIconTone(
    private val light: Pair<Color, Color>,
    private val dark: Pair<Color, Color>
) {
    BLUE(Color(0xFFD7E3FF) to Color(0xFF005AC1), Color(0xFF004A77) to Color(0xFFC2E7FF)),
    ROSE(Color(0xFFFFD8E4) to Color(0xFF631835), Color(0xFF7D5260) to Color(0xFFFFD8E4)),
    PINK(Color(0xFFFFD8EC) to Color(0xFF631B4B), Color(0xFF633B48) to Color(0xFFFFD8EC)),
    AMBER(Color(0xFFFFDEAC) to Color(0xFF281900), Color(0xFF6E4E13) to Color(0xFFFFDEAC)),
    SLATE(Color(0xFFD7E3FF) to Color(0xFF253347), Color(0xFF3E4C63) to Color(0xFFD7E3FF)),
    INDIGO(Color(0xFFD9E2FF) to Color(0xFF27304E), Color(0xFF3B4869) to Color(0xFFD9E2FF)),
    GREEN(Color(0xFFCBEFD0) to Color(0xFF042106), Color(0xFF324F34) to Color(0xFFCBEFD0)),
    TEAL(Color(0xFFACEFEE) to Color(0xFF002022), Color(0xFF004D61) to Color(0xFFACEFEE)),
    STEEL(Color(0xFFD6EAF5) to Color(0xFF103548), Color(0xFF37474F) to Color(0xFFBBD9E8)),
    GRAY(Color(0xFFEFF1F7) to Color(0xFF44474F), Color(0xFF3F474D) to Color(0xFFDEE3EB));

    fun colors(isDark: Boolean): Pair<Color, Color> = if (isDark) dark else light
}

private val SettingsCategory.iconTone: SettingsIconTone
    get() = when (this) {
        SettingsCategory.LIBRARY -> SettingsIconTone.BLUE
        SettingsCategory.APPEARANCE -> SettingsIconTone.ROSE
        SettingsCategory.PLAYBACK -> SettingsIconTone.PINK
        SettingsCategory.BEHAVIOR -> SettingsIconTone.SLATE
        SettingsCategory.BACKUP_RESTORE -> SettingsIconTone.INDIGO
        SettingsCategory.DEVELOPER -> SettingsIconTone.GREEN
        SettingsCategory.EQUALIZER -> SettingsIconTone.AMBER
        SettingsCategory.DEVICE_CAPABILITIES -> SettingsIconTone.TEAL
        SettingsCategory.ABOUT -> SettingsIconTone.GRAY
    }

/** A row of the main Settings list. */
internal sealed interface MainSettingsEntry {
    val iconTone: SettingsIconTone
    val route: String

    /** A row drawn from the category's own title, subtitle and icon. */
    data class Category(val category: SettingsCategory) : MainSettingsEntry {
        override val iconTone: SettingsIconTone
            get() = category.iconTone

        override val route: String
            get() = when (category) {
                SettingsCategory.EQUALIZER -> Screen.Equalizer.createRoute()
                SettingsCategory.DEVICE_CAPABILITIES -> Screen.DeviceCapabilities.createRoute()
                SettingsCategory.ABOUT -> Screen.About.route
                else -> Screen.SettingsCategory.createRoute(category.id)
            }
    }

    /** A row for a settings screen that is not a [SettingsCategory]. */
    enum class Destination(
        @StringRes val titleRes: Int,
        @StringRes val subtitleRes: Int,
        val icon: ImageVector,
        override val iconTone: SettingsIconTone,
        override val route: String
    ) : MainSettingsEntry {
        // The lyrics options belong to Playback, so the row shares its tone.
        LYRICS(
            titleRes = R.string.setcat_lyrics_title,
            subtitleRes = R.string.setcat_lyrics_subtitle,
            icon = Icons.Rounded.Lyrics,
            iconTone = SettingsIconTone.PINK,
            route = Screen.LyricsSettings.createRoute()
        ),
        DOWNLOADS(
            titleRes = R.string.cloud_downloads_title,
            subtitleRes = R.string.cloud_downloads_settings_subtitle,
            icon = Icons.Rounded.CloudDownload,
            iconTone = SettingsIconTone.BLUE,
            route = Screen.CloudDownloads.createRoute()
        ),
        ACCOUNTS(
            titleRes = R.string.settings_accounts_row_title,
            subtitleRes = R.string.settings_accounts_row_subtitle,
            icon = Icons.Rounded.AccountCircle,
            iconTone = SettingsIconTone.STEEL,
            route = Screen.Accounts.createRoute()
        ),
        UPDATES(
            titleRes = R.string.updates_title,
            subtitleRes = R.string.updates_settings_subtitle,
            icon = Icons.Rounded.SystemUpdate,
            iconTone = SettingsIconTone.GREEN,
            route = Screen.Updates.route
        )
    }
}

/**
 * Every row of the main Settings list, in display order. Row shapes and the gaps between rows
 * are derived from this list, so adding a row here cannot leave the group outline out of step.
 */
internal val mainSettingsEntries: List<MainSettingsEntry> = buildList {
    SettingsCategory.entries
        .filter { it != SettingsCategory.DEVICE_CAPABILITIES && it != SettingsCategory.ABOUT }
        .forEach { category ->
            add(MainSettingsEntry.Category(category))
            if (category == SettingsCategory.PLAYBACK) add(MainSettingsEntry.Destination.LYRICS)
        }
    add(MainSettingsEntry.Destination.DOWNLOADS)
    add(MainSettingsEntry.Category(SettingsCategory.DEVICE_CAPABILITIES))
    add(MainSettingsEntry.Destination.ACCOUNTS)
    add(MainSettingsEntry.Destination.UPDATES)
    add(MainSettingsEntry.Category(SettingsCategory.ABOUT))
}

private val SingleGroupItemShape = RoundedCornerShape(24.dp)
private val FirstGroupItemShape =
    RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
private val MiddleGroupItemShape = RoundedCornerShape(4.dp)
private val LastGroupItemShape =
    RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 24.dp, bottomEnd = 24.dp)

/** Shape of row [index] in a group of [count] rows: only the group's outer corners are fully rounded. */
internal fun settingsGroupItemShape(index: Int, count: Int): Shape = when {
    count == 1 -> SingleGroupItemShape
    index == 0 -> FirstGroupItemShape
    index == count - 1 -> LastGroupItemShape
    else -> MiddleGroupItemShape
}
