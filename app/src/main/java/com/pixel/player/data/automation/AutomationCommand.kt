package com.pixel.player.data.automation

import android.os.Bundle

/**
 * A playback command from an automation app (Tasker, Automate, MacroDroid), parsed and
 * validated from a broadcast. docs/automation.md documents the actions and extras.
 *
 * [parse] is the only way in: unknown actions, missing or malformed extras, and values out of
 * range are rejected rather than guessed. The service parses the forwarded [toBundle] again, so
 * a command that reaches it any other way gets the same checks.
 */
sealed interface AutomationCommand {
    data object Play : AutomationCommand
    data object Pause : AutomationCommand
    data object TogglePlayback : AutomationCommand
    data object Next : AutomationCommand
    data object Previous : AutomationCommand
    data object ShuffleAll : AutomationCommand

    /** By [id] when given, else by [name]; at least one is set. */
    data class PlayPlaylist(val id: String?, val name: String?, val shuffle: Boolean) : AutomationCommand

    data class PlayAlbum(val album: String, val artist: String?, val shuffle: Boolean) : AutomationCommand

    data class PlayArtist(val artist: String, val shuffle: Boolean) : AutomationCommand

    /** A Smart Mix for [prompt] of at most [length] songs. */
    data class SmartMix(val prompt: String, val length: Int) : AutomationCommand

    /** A sleep timer of [minutes]; 0 cancels the running one. */
    data class SleepTimer(val minutes: Int) : AutomationCommand

    companion object {
        const val ACTION_PREFIX = "com.pixel.player.automation."
        const val ACTION_PLAY = ACTION_PREFIX + "PLAY"
        const val ACTION_PAUSE = ACTION_PREFIX + "PAUSE"
        const val ACTION_TOGGLE_PLAYBACK = ACTION_PREFIX + "TOGGLE_PLAYBACK"
        const val ACTION_NEXT = ACTION_PREFIX + "NEXT"
        const val ACTION_PREVIOUS = ACTION_PREFIX + "PREVIOUS"
        const val ACTION_PLAY_PLAYLIST = ACTION_PREFIX + "PLAY_PLAYLIST"
        const val ACTION_PLAY_ALBUM = ACTION_PREFIX + "PLAY_ALBUM"
        const val ACTION_PLAY_ARTIST = ACTION_PREFIX + "PLAY_ARTIST"
        const val ACTION_SMART_MIX = ACTION_PREFIX + "SMART_MIX"
        const val ACTION_SHUFFLE_ALL = ACTION_PREFIX + "SHUFFLE_ALL"
        const val ACTION_SLEEP_TIMER = ACTION_PREFIX + "SLEEP_TIMER"

        const val EXTRA_PLAYLIST_ID = "playlist_id"
        const val EXTRA_PLAYLIST_NAME = "playlist_name"
        const val EXTRA_ALBUM = "album"
        const val EXTRA_ARTIST = "artist"
        const val EXTRA_PROMPT = "prompt"
        const val EXTRA_LENGTH = "length"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_SHUFFLE = "shuffle"

        /** Where [toBundle] keeps the action, next to the extras. */
        internal const val KEY_ACTION = "automation_action"

        const val MAX_NAME_LENGTH = 200
        const val MAX_PROMPT_LENGTH = 500
        const val DEFAULT_MIX_LENGTH = 25
        const val MAX_MIX_LENGTH = 100
        const val MAX_SLEEP_MINUTES = 24 * 60

        val ACTIONS = listOf(
            ACTION_PLAY, ACTION_PAUSE, ACTION_TOGGLE_PLAYBACK, ACTION_NEXT, ACTION_PREVIOUS,
            ACTION_PLAY_PLAYLIST, ACTION_PLAY_ALBUM, ACTION_PLAY_ARTIST, ACTION_SMART_MIX,
            ACTION_SHUFFLE_ALL, ACTION_SLEEP_TIMER,
        )

        private val CONTROL_CHARACTERS = Regex("\\p{Cntrl}")

        /**
         * The command for [action] with the extras [extra] returns by key, or null when the action
         * is unknown or an extra is missing or invalid. Automation apps guess the type of an
         * extra, so numbers and booleans are accepted as text, and names (an album called 1989)
         * as numbers and booleans.
         */
        fun parse(action: String?, extra: (String) -> Any?): AutomationCommand? {
            fun text(key: String, maxLength: Int): String? {
                val value = when (val raw = extra(key)) {
                    is String -> raw
                    is Number, is Boolean -> raw.toString()
                    else -> return null
                }
                return value.replace(CONTROL_CHARACTERS, " ").trim()
                    .takeIf { it.isNotEmpty() && it.length <= maxLength }
            }
            // A present but malformed flag rejects the command instead of silently defaulting.
            fun flag(key: String): Boolean? = when (val value = extra(key)) {
                null -> false
                is Boolean -> value
                is String -> value.trim().lowercase().toBooleanStrictOrNull()
                else -> null
            }
            fun number(key: String): Int? = when (val value = extra(key)) {
                is Int -> value
                is Long -> value.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()
                is String -> value.trim().toIntOrNull()
                else -> null
            }

            return when (action) {
                ACTION_PLAY -> Play
                ACTION_PAUSE -> Pause
                ACTION_TOGGLE_PLAYBACK -> TogglePlayback
                ACTION_NEXT -> Next
                ACTION_PREVIOUS -> Previous
                ACTION_SHUFFLE_ALL -> ShuffleAll
                ACTION_PLAY_PLAYLIST -> {
                    val id = text(EXTRA_PLAYLIST_ID, MAX_NAME_LENGTH)
                    val name = text(EXTRA_PLAYLIST_NAME, MAX_NAME_LENGTH)
                    if (id == null && name == null) return null
                    PlayPlaylist(id, name, flag(EXTRA_SHUFFLE) ?: return null)
                }
                ACTION_PLAY_ALBUM -> {
                    val album = text(EXTRA_ALBUM, MAX_NAME_LENGTH) ?: return null
                    val artist = if (extra(EXTRA_ARTIST) == null) null else text(EXTRA_ARTIST, MAX_NAME_LENGTH) ?: return null
                    PlayAlbum(album, artist, flag(EXTRA_SHUFFLE) ?: return null)
                }
                ACTION_PLAY_ARTIST -> {
                    val artist = text(EXTRA_ARTIST, MAX_NAME_LENGTH) ?: return null
                    PlayArtist(artist, flag(EXTRA_SHUFFLE) ?: return null)
                }
                ACTION_SMART_MIX -> {
                    val prompt = text(EXTRA_PROMPT, MAX_PROMPT_LENGTH) ?: return null
                    val length = if (extra(EXTRA_LENGTH) == null) {
                        DEFAULT_MIX_LENGTH
                    } else {
                        number(EXTRA_LENGTH)?.takeIf { it in 1..MAX_MIX_LENGTH } ?: return null
                    }
                    SmartMix(prompt, length)
                }
                ACTION_SLEEP_TIMER -> {
                    val minutes = number(EXTRA_MINUTES)?.takeIf { it in 0..MAX_SLEEP_MINUTES } ?: return null
                    SleepTimer(minutes)
                }
                else -> null
            }
        }

        /** Parses a broadcast's [action] and [extras], catching malformed/poisoned Bundles safely. */
        fun fromIntent(action: String?, extras: Bundle?): AutomationCommand? {
            if (action == null || action !in ACTIONS) return null
            return try {
                parse(action) { key -> extras?.let { readExtra(it, key) } }
            } catch (_: RuntimeException) {
                null
            }
        }

        /** Parses what [toBundle] wrote, catching malformed/poisoned Bundles safely. */
        fun fromBundle(bundle: Bundle): AutomationCommand? = try {
            parse(bundle.getString(KEY_ACTION)) { key -> readExtra(bundle, key) }
        } catch (_: RuntimeException) {
            null
        }

        @Suppress("DEPRECATION") // Typed getters would reject extras sent as a different type.
        private fun readExtra(bundle: Bundle, key: String): Any? = bundle.get(key)
    }
}

/** The command as action and canonical extras, for [AutomationCommand.fromBundle]. */
fun AutomationCommand.toBundle(): Bundle = Bundle().apply {
    putString(AutomationCommand.KEY_ACTION, action)
    when (val command = this@toBundle) {
        is AutomationCommand.PlayPlaylist -> {
            command.id?.let { putString(AutomationCommand.EXTRA_PLAYLIST_ID, it) }
            command.name?.let { putString(AutomationCommand.EXTRA_PLAYLIST_NAME, it) }
            putBoolean(AutomationCommand.EXTRA_SHUFFLE, command.shuffle)
        }
        is AutomationCommand.PlayAlbum -> {
            putString(AutomationCommand.EXTRA_ALBUM, command.album)
            command.artist?.let { putString(AutomationCommand.EXTRA_ARTIST, it) }
            putBoolean(AutomationCommand.EXTRA_SHUFFLE, command.shuffle)
        }
        is AutomationCommand.PlayArtist -> {
            putString(AutomationCommand.EXTRA_ARTIST, command.artist)
            putBoolean(AutomationCommand.EXTRA_SHUFFLE, command.shuffle)
        }
        is AutomationCommand.SmartMix -> {
            putString(AutomationCommand.EXTRA_PROMPT, command.prompt)
            putInt(AutomationCommand.EXTRA_LENGTH, command.length)
        }
        is AutomationCommand.SleepTimer -> putInt(AutomationCommand.EXTRA_MINUTES, command.minutes)
        else -> Unit
    }
}

/** The broadcast action of this command. */
val AutomationCommand.action: String
    get() = when (this) {
        AutomationCommand.Play -> AutomationCommand.ACTION_PLAY
        AutomationCommand.Pause -> AutomationCommand.ACTION_PAUSE
        AutomationCommand.TogglePlayback -> AutomationCommand.ACTION_TOGGLE_PLAYBACK
        AutomationCommand.Next -> AutomationCommand.ACTION_NEXT
        AutomationCommand.Previous -> AutomationCommand.ACTION_PREVIOUS
        AutomationCommand.ShuffleAll -> AutomationCommand.ACTION_SHUFFLE_ALL
        is AutomationCommand.PlayPlaylist -> AutomationCommand.ACTION_PLAY_PLAYLIST
        is AutomationCommand.PlayAlbum -> AutomationCommand.ACTION_PLAY_ALBUM
        is AutomationCommand.PlayArtist -> AutomationCommand.ACTION_PLAY_ARTIST
        is AutomationCommand.SmartMix -> AutomationCommand.ACTION_SMART_MIX
        is AutomationCommand.SleepTimer -> AutomationCommand.ACTION_SLEEP_TIMER
    }
