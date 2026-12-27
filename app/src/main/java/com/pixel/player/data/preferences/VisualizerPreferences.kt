package com.pixel.player.data.preferences

import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

enum class VisualizerStyle(val storageKey: String) {
    /** Bars that rise from the bottom of the screen. */
    BARS("bars"),

    /** A band across the middle, the same above and below it. */
    WAVE("wave"),

    /** Bars around the cover. */
    RING("ring"),

    /** Soft curtains of light. */
    AURORA("aurora"),

    /** Dots that drift out from the center. */
    PARTICLES("particles"),

    /** Nested shapes that swell with the music. */
    SHAPES("shapes");

    val next: VisualizerStyle get() = entries[(ordinal + 1) % entries.size]

    companion object {
        val DEFAULT = RING

        fun fromStorageKey(key: String?): VisualizerStyle = entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }
}

/** @property reactivityPercent how far the music moves the picture; 100 is normal. */
@Immutable
data class VisualizerPreferences(
    val style: VisualizerStyle = VisualizerStyle.DEFAULT,
    val reactivityPercent: Int = DEFAULT_REACTIVITY,
    val showCover: Boolean = true,
    val showTitle: Boolean = false,
    val reactToBeat: Boolean = true
) {
    companion object {
        const val MIN_REACTIVITY = 50
        const val MAX_REACTIVITY = 150
        const val DEFAULT_REACTIVITY = 100

        internal val STYLE = stringPreferencesKey("visualizer_style")
        internal val REACTIVITY = intPreferencesKey("visualizer_reactivity_percent")
        internal val SHOW_COVER = booleanPreferencesKey("visualizer_show_cover")
        internal val SHOW_TITLE = booleanPreferencesKey("visualizer_show_title")
        internal val REACT_TO_BEAT = booleanPreferencesKey("visualizer_react_to_beat")

        fun from(preferences: Preferences): VisualizerPreferences = VisualizerPreferences(
            style = VisualizerStyle.fromStorageKey(preferences[STYLE]),
            reactivityPercent = (preferences[REACTIVITY] ?: DEFAULT_REACTIVITY)
                .coerceIn(MIN_REACTIVITY, MAX_REACTIVITY),
            showCover = preferences[SHOW_COVER] ?: true,
            showTitle = preferences[SHOW_TITLE] ?: false,
            reactToBeat = preferences[REACT_TO_BEAT] ?: true
        )
    }
}

class VisualizerPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    val preferencesFlow: Flow<VisualizerPreferences> =
        dataStore.data.map(VisualizerPreferences::from).distinctUntilChanged()

    suspend fun setStyle(style: VisualizerStyle) {
        dataStore.edit { it[VisualizerPreferences.STYLE] = style.storageKey }
    }

    suspend fun setReactivityPercent(percent: Int) {
        dataStore.edit {
            it[VisualizerPreferences.REACTIVITY] =
                percent.coerceIn(VisualizerPreferences.MIN_REACTIVITY, VisualizerPreferences.MAX_REACTIVITY)
        }
    }

    suspend fun setShowCover(show: Boolean) {
        dataStore.edit { it[VisualizerPreferences.SHOW_COVER] = show }
    }

    suspend fun setShowTitle(show: Boolean) {
        dataStore.edit { it[VisualizerPreferences.SHOW_TITLE] = show }
    }

    suspend fun setReactToBeat(react: Boolean) {
        dataStore.edit { it[VisualizerPreferences.REACT_TO_BEAT] = react }
    }
}
