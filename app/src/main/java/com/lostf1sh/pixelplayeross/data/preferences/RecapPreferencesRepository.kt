package com.lostf1sh.pixelplayeross.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.lostf1sh.pixelplayeross.data.stats.RecapCadence
import com.lostf1sh.pixelplayeross.data.stats.RecapPeriod
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Where the recap story takes its colours from. */
enum class RecapColorSource { APP_THEME, TOP_SONG_ARTWORK }

/**
 * The chapters of the recap story, in play order. [INTRO] and [SUMMARY] always play; the others
 * can be hidden in the recap settings, and are skipped anyway when a period has nothing for them.
 */
enum class RecapChapter(val alwaysOn: Boolean = false) {
    INTRO(alwaysOn = true),
    MINUTES,
    MONTHS,
    CLOCK,
    DEDICATION,
    GENRES,
    DECADE,
    TOP_ALBUMS,
    TOP_ARTISTS,
    TOP_SONGS,
    SUMMARY(alwaysOn = true)
}

data class RecapSettings(
    val cadence: RecapCadence = RecapCadence.YEARLY,
    /** Whether slides move on by themselves (still never with animations off or touch exploration on). */
    val autoAdvance: Boolean = true,
    val colorSource: RecapColorSource = RecapColorSource.APP_THEME,
    /** Never contains an [RecapChapter.alwaysOn] chapter. */
    val hiddenChapters: Set<RecapChapter> = emptySet()
)

/**
 * Recap settings, in the shared settings store so they travel with settings backups.
 */
@Singleton
class RecapPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    private object Keys {
        val CADENCE = stringPreferencesKey("recap_cadence")
        val AUTO_ADVANCE = booleanPreferencesKey("recap_auto_advance")
        val COLOR_SOURCE = stringPreferencesKey("recap_color_source")
        val HIDDEN_CHAPTERS = stringSetPreferencesKey("recap_hidden_chapters")
        val HOME_CARD_DISMISSED_PERIOD = stringPreferencesKey("recap_home_card_dismissed_period")

        /** Before monthly recaps only a year could be dismissed; read until the next dismissal. */
        val LEGACY_HOME_CARD_DISMISSED_YEAR = intPreferencesKey("recap_home_card_dismissed_year")
    }

    val settingsFlow: Flow<RecapSettings> = dataStore.data.map { prefs ->
        RecapSettings(
            cadence = enumOrNull<RecapCadence>(prefs[Keys.CADENCE]) ?: RecapCadence.YEARLY,
            autoAdvance = prefs[Keys.AUTO_ADVANCE] ?: true,
            colorSource = enumOrNull<RecapColorSource>(prefs[Keys.COLOR_SOURCE]) ?: RecapColorSource.APP_THEME,
            hiddenChapters = prefs[Keys.HIDDEN_CHAPTERS].orEmpty()
                .mapNotNullTo(HashSet()) { enumOrNull<RecapChapter>(it)?.takeUnless { chapter -> chapter.alwaysOn } }
        )
    }.distinctUntilChanged()

    /** Id of the period whose Home recap card the user dismissed, or null when none was. */
    val homeCardDismissedPeriodFlow: Flow<String?> = dataStore.data.map { prefs ->
        prefs[Keys.HOME_CARD_DISMISSED_PERIOD]
            ?: prefs[Keys.LEGACY_HOME_CARD_DISMISSED_YEAR]?.takeIf { it > 0 }?.let { RecapPeriod.Year(it).id }
    }.distinctUntilChanged()

    suspend fun setCadence(cadence: RecapCadence) {
        dataStore.edit { it[Keys.CADENCE] = cadence.name }
    }

    suspend fun setAutoAdvance(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_ADVANCE] = enabled }
    }

    suspend fun setColorSource(source: RecapColorSource) {
        dataStore.edit { it[Keys.COLOR_SOURCE] = source.name }
    }

    suspend fun setChapterVisible(chapter: RecapChapter, visible: Boolean) {
        if (chapter.alwaysOn) return
        dataStore.edit { prefs ->
            val hidden = prefs[Keys.HIDDEN_CHAPTERS].orEmpty()
            prefs[Keys.HIDDEN_CHAPTERS] = if (visible) hidden - chapter.name else hidden + chapter.name
        }
    }

    suspend fun setHomeCardDismissed(period: RecapPeriod) {
        dataStore.edit { prefs ->
            prefs[Keys.HOME_CARD_DISMISSED_PERIOD] = period.id
            prefs.remove(Keys.LEGACY_HOME_CARD_DISMISSED_YEAR)
        }
    }

    private inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? =
        name?.let { raw -> enumValues<E>().firstOrNull { it.name == raw } }
}
