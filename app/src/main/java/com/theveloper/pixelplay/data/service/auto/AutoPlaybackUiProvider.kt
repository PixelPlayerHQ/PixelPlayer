package com.theveloper.pixelplay.data.service.auto

import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.service.MusicNotificationProvider

/**
 * Provides Pixel Theme playback UI configuration, slot reservations, controller detection,
 * and custom transport controls tailored for Android Auto head-unit playback screens.
 */
@OptIn(UnstableApi::class)
object AutoPlaybackUiProvider {

    private val ANDROID_AUTO_PACKAGE_PREFIXES = listOf(
        "com.google.android.projection.gearhead",
        "com.google.android.gms.car",
        "com.google.android.apps.automotive",
        "com.google.android.carassistant",
        "com.android.car.media",
        "com.android.car.carlauncher",
    )

    private val ANDROID_AUTO_HINT_MARKERS = listOf(
        "automotive",
        "android.car",
        "gearhead",
    )

    fun isAndroidAutoController(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): Boolean {
        return isAndroidAutoController(
            packageName = controller.packageName,
            connectionHintKeys = controller.connectionHints.keySet(),
            isAutoCompanion = runCatching { session.isAutoCompanionController(controller) }
                .getOrDefault(false)
        )
    }

    fun isAndroidAutoController(
        packageName: String,
        connectionHintKeys: Set<String>,
        isAutoCompanion: Boolean = false
    ): Boolean {
        if (isAutoCompanion) return true
        if (ANDROID_AUTO_PACKAGE_PREFIXES.any { packageName.startsWith(it) }) {
            return true
        }
        return connectionHintKeys.any { key ->
            ANDROID_AUTO_HINT_MARKERS.any { marker ->
                key.contains(marker, ignoreCase = true)
            }
        }
    }

    /**
     * Reserves the Skip Previous and Skip Next slots on Android Auto's playback screen so
     * custom actions never jump into primary transport positions.
     */
    fun buildAutoSessionExtras(): Bundle {
        return Bundle().apply {
            putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
            putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
        }
    }

    /**
     * Builds Pixel Theme custom transport controls for Android Auto's playback screen matching
     * the mobile player layout:
     * 1. Shuffle is placed to the left of Skip Previous (`SLOT_BACK_SECONDARY`).
     * 2. Repeat is placed to the right of Skip Next (`SLOT_FORWARD_SECONDARY`).
     * 3. Favorite (Heart) toggle is aligned alongside playback controls.
     * 4. State is dynamically reflected (active vs inactive) for Shuffle, Repeat, and Favorite
     *    using both standard `CommandButton.ICON_` definitions and PixelPlay rounded vector drawables.
     */
    fun buildAutoMediaButtonPreferences(
        isFavorite: Boolean,
        isShuffleEnabled: Boolean,
        repeatMode: @Player.RepeatMode Int,
        favoriteLabel: String,
        shuffleLabel: String,
        repeatLabel: String
    ): List<CommandButton> {
        val shuffleIcon = if (isShuffleEnabled) {
            CommandButton.ICON_SHUFFLE_ON
        } else {
            CommandButton.ICON_SHUFFLE_OFF
        }
        val shuffleCommandAction = if (isShuffleEnabled) {
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF
        } else {
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON
        }
        val shuffleExtras = Bundle().apply {
            putInt(MediaConstants.EXTRAS_KEY_COMMAND_BUTTON_ICON_COMPAT, shuffleIcon)
        }
        val shuffleButton = CommandButton.Builder(shuffleIcon)
            .setCustomIconResId(
                if (isShuffleEnabled) R.drawable.rounded_shuffle_on_24 else R.drawable.rounded_shuffle_24
            )
            .setDisplayName(shuffleLabel)
            .setSessionCommand(SessionCommand(shuffleCommandAction, shuffleExtras))
            .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build()

        val repeatIcon = when (repeatMode) {
            Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
            Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
            else -> CommandButton.ICON_REPEAT_OFF
        }
        val repeatIconRes = when (repeatMode) {
            Player.REPEAT_MODE_ONE -> R.drawable.rounded_repeat_one_on_24
            Player.REPEAT_MODE_ALL -> R.drawable.rounded_repeat_on_24
            else -> R.drawable.rounded_repeat_24
        }
        val repeatExtras = Bundle().apply {
            putInt(MediaConstants.EXTRAS_KEY_COMMAND_BUTTON_ICON_COMPAT, repeatIcon)
        }
        val repeatButton = CommandButton.Builder(repeatIcon)
            .setCustomIconResId(repeatIconRes)
            .setDisplayName(repeatLabel)
            .setSessionCommand(
                SessionCommand(
                    MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE,
                    repeatExtras
                )
            )
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build()

        val likeIcon = if (isFavorite) {
            CommandButton.ICON_HEART_FILLED
        } else {
            CommandButton.ICON_HEART_UNFILLED
        }
        val likeExtras = Bundle().apply {
            putInt(MediaConstants.EXTRAS_KEY_COMMAND_BUTTON_ICON_COMPAT, likeIcon)
        }
        val likeButton = CommandButton.Builder(likeIcon)
            .setCustomIconResId(
                if (isFavorite) R.drawable.rounded_favorite_on_24 else R.drawable.rounded_favorite_24
            )
            .setDisplayName(favoriteLabel)
            .setSessionCommand(
                SessionCommand(MusicNotificationProvider.CUSTOM_COMMAND_LIKE, likeExtras)
            )
            .setSlots(
                CommandButton.SLOT_FORWARD_SECONDARY,
                CommandButton.SLOT_BACK_SECONDARY,
                CommandButton.SLOT_OVERFLOW
            )
            .build()

        return listOf(shuffleButton, repeatButton, likeButton)
    }

    /**
     * Detects whether a `MediaItem` received in `onSetMediaItems` / `onAddMediaItems` originated
     * from an Android Auto / Assistant `onPlayFromSearch` or generic "Play music" request.
     */
    fun isVoiceOrGenericPlayRequest(item: MediaItem): Boolean {
        if (item.requestMetadata.searchQuery != null) return true
        return item.mediaId.isEmpty() &&
            item.requestMetadata.mediaUri == null &&
            item.localConfiguration == null
    }
}
