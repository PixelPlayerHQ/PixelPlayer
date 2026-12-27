package com.pixel.player.data.preferences

import androidx.compose.runtime.Immutable
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/** The fonts lyrics can be shown in. */
enum class LyricsFont(val storageValue: String) {
    /** The font of the rest of the app, which can be the system's. */
    APP("app"),
    SYSTEM("system"),
    CLEAN("clean"),
    WIDE("wide"),
    NARROW("narrow"),
    SLANTED("slanted"),
    POSTER("poster"),
    TALL("tall");

    companion object {
        fun fromStorage(value: String?): LyricsFont = entries.firstOrNull { it.storageValue == value } ?: APP
    }
}

enum class LyricsTextEffect(val storageValue: String) {
    FILLED("filled"),
    OUTLINE("outline");

    companion object {
        fun fromStorage(value: String?): LyricsTextEffect =
            entries.firstOrNull { it.storageValue == value } ?: FILLED
    }
}

/** How the letters of one kind of lyrics line look. */
@Immutable
data class LyricsLineLook(
    val font: LyricsFont = LyricsFont.APP,
    /** One of [WEIGHTS], or null for the weight the lyrics view picks itself. */
    val weight: Int? = null,
    val effect: LyricsTextEffect = LyricsTextEffect.FILLED,
    val outlineStrength: Float = DEFAULT_OUTLINE_STRENGTH
) {
    /** Whether a line looks as it does without any choice; the strength only shows with an outline. */
    val isPlain: Boolean
        get() = font == LyricsFont.APP && weight == null && effect == LyricsTextEffect.FILLED

    companion object {
        val WEIGHTS = listOf(300, 400, 500, 600, 700, 800, 900)

        const val MIN_OUTLINE_STRENGTH = 1f
        const val MAX_OUTLINE_STRENGTH = 5f
        const val DEFAULT_OUTLINE_STRENGTH = 3f
    }
}

/** The look of the line being sung and of all other lines, shared by the settings and the lyrics views. */
@Immutable
data class LyricsTypography(
    val upcoming: LyricsLineLook = LyricsLineLook(),
    val current: LyricsLineLook = LyricsLineLook(),
    /** How much larger the current line is than the others, in sp. */
    val currentExtraSizeSp: Float = 0f
) {
    val isPlain: Boolean
        get() = upcoming.isPlain && current.isPlain && currentExtraSizeSp == 0f

    fun writeTo(preferences: MutablePreferences) {
        UPCOMING_KEYS.write(preferences, upcoming)
        CURRENT_KEYS.write(preferences, current)
        preferences[CURRENT_EXTRA_SIZE_KEY] = currentExtraSizeSp
    }

    companion object {
        const val MAX_EXTRA_SIZE_SP = 12f

        internal val UPCOMING_KEYS = LineLookKeys("lyrics_upcoming")
        internal val CURRENT_KEYS = LineLookKeys("lyrics_current")
        internal val CURRENT_EXTRA_SIZE_KEY = floatPreferencesKey("lyrics_current_extra_size_sp")

        fun from(preferences: Preferences): LyricsTypography = LyricsTypography(
            upcoming = UPCOMING_KEYS.read(preferences),
            current = CURRENT_KEYS.read(preferences),
            currentExtraSizeSp = preferences[CURRENT_EXTRA_SIZE_KEY]
                ?.takeUnless(Float::isNaN)
                ?.coerceIn(0f, MAX_EXTRA_SIZE_SP)
                ?: 0f
        )
    }
}

internal class LineLookKeys(prefix: String) {
    val font = stringPreferencesKey("${prefix}_font")
    val weight = intPreferencesKey("${prefix}_weight")
    val effect = stringPreferencesKey("${prefix}_effect")
    val outlineStrength = floatPreferencesKey("${prefix}_outline_strength")

    fun read(preferences: Preferences) = LyricsLineLook(
        font = LyricsFont.fromStorage(preferences[font]),
        weight = preferences[weight]?.takeIf { it in LyricsLineLook.WEIGHTS },
        effect = LyricsTextEffect.fromStorage(preferences[effect]),
        outlineStrength = preferences[outlineStrength]
            ?.takeUnless(Float::isNaN)
            ?.coerceIn(LyricsLineLook.MIN_OUTLINE_STRENGTH, LyricsLineLook.MAX_OUTLINE_STRENGTH)
            ?: LyricsLineLook.DEFAULT_OUTLINE_STRENGTH
    )

    fun write(preferences: MutablePreferences, look: LyricsLineLook) {
        preferences[font] = look.font.storageValue
        if (look.weight == null) preferences.remove(weight) else preferences[weight] = look.weight
        preferences[effect] = look.effect.storageValue
        preferences[outlineStrength] = look.outlineStrength
    }
}
