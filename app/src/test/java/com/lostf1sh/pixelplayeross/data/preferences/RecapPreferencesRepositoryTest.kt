package com.lostf1sh.pixelplayeross.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.stats.RecapCadence
import com.lostf1sh.pixelplayeross.data.stats.RecapPeriod
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

class RecapPreferencesRepositoryTest {

    private val tempDir: Path = Files.createTempDirectory("recap-preferences-test")

    @AfterEach
    fun tearDown() {
        tempDir.toFile().deleteRecursively()
    }

    private fun TestScope.dataStore() = PreferenceDataStoreFactory.create(
        scope = backgroundScope,
        produceFile = { tempDir.resolve("settings.preferences_pb").toFile() }
    )

    @Test
    fun `settings default to yearly, auto-advance, app colours and every slide`() = runTest {
        val repository = RecapPreferencesRepository(dataStore())

        assertThat(repository.settingsFlow.first()).isEqualTo(RecapSettings())
        assertThat(repository.homeCardDismissedPeriodFlow.first()).isNull()
    }

    @Test
    fun `settings persist`() = runTest {
        val repository = RecapPreferencesRepository(dataStore())

        repository.setCadence(RecapCadence.MONTHLY)
        repository.setAutoAdvance(false)
        repository.setColorSource(RecapColorSource.TOP_SONG_ARTWORK)
        repository.setChapterVisible(RecapChapter.GENRES, false)
        repository.setChapterVisible(RecapChapter.CLOCK, false)
        repository.setChapterVisible(RecapChapter.CLOCK, true)

        assertThat(repository.settingsFlow.first()).isEqualTo(
            RecapSettings(
                cadence = RecapCadence.MONTHLY,
                autoAdvance = false,
                colorSource = RecapColorSource.TOP_SONG_ARTWORK,
                hiddenChapters = setOf(RecapChapter.GENRES)
            )
        )
    }

    @Test
    fun `intro and summary can never be hidden, even from a restored backup`() = runTest {
        val store = dataStore()
        val repository = RecapPreferencesRepository(store)

        repository.setChapterVisible(RecapChapter.INTRO, false)
        store.edit { it[stringSetPreferencesKey("recap_hidden_chapters")] = setOf("SUMMARY", "DECADE", "NOT_A_SLIDE") }

        assertThat(repository.settingsFlow.first().hiddenChapters).containsExactly(RecapChapter.DECADE)
    }

    @Test
    fun `unknown stored values fall back to the defaults`() = runTest {
        val store = dataStore()
        store.edit {
            it[stringPreferencesKey("recap_cadence")] = "WEEKLY"
            it[stringPreferencesKey("recap_color_source")] = "NEON"
        }

        val settings = RecapPreferencesRepository(store).settingsFlow.first()

        assertThat(settings.cadence).isEqualTo(RecapCadence.YEARLY)
        assertThat(settings.colorSource).isEqualTo(RecapColorSource.APP_THEME)
    }

    @Test
    fun `a year dismissed before monthly recaps still counts until the next dismissal replaces it`() = runTest {
        val store = dataStore()
        store.edit { it[intPreferencesKey("recap_home_card_dismissed_year")] = 2025 }
        val repository = RecapPreferencesRepository(store)

        assertThat(repository.homeCardDismissedPeriodFlow.first()).isEqualTo(RecapPeriod.Year(2025).id)

        repository.setHomeCardDismissed(RecapPeriod.Month(2026, 9))

        assertThat(repository.homeCardDismissedPeriodFlow.first()).isEqualTo("m2026-09")
        assertThat(store.data.first()[intPreferencesKey("recap_home_card_dismissed_year")]).isNull()
    }
}
