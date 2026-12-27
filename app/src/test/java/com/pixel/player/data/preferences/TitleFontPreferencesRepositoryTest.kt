package com.pixel.player.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class TitleFontPreferencesRepositoryTest {

    @Test
    fun `the title font is kept and an unknown one falls back to the default`(@TempDir tempDir: Path) = runTest {
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { tempDir.resolve("settings.preferences_pb").toFile() }
        )
        val repository = TitleFontPreferencesRepository(dataStore)
        assertEquals(TitleFont.DEFAULT, repository.titleFontFlow.first())

        repository.setTitleFont(TitleFont.CONDENSED)
        assertEquals(TitleFont.CONDENSED, repository.titleFontFlow.first())

        dataStore.edit { it[stringPreferencesKey("title_font")] = "from_a_newer_version" }
        assertEquals(TitleFont.DEFAULT, repository.titleFontFlow.first())
    }
}
