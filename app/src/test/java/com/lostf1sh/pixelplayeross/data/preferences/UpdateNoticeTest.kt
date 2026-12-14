package com.lostf1sh.pixelplayeross.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class UpdateNoticeTest {
    @Test
    fun `fresh install stays silent and upgrades appear once even after a restore`(@TempDir dir: Path) = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            dir.resolve("settings.preferences_pb").toFile()
        }
        val preferences = UserPreferencesRepository(store, Json)
        assertThat(preferences.consumeUpdateNotice(100, upgradedInstall = false)).isFalse()
        assertThat(preferences.consumeUpdateNotice(101, upgradedInstall = true)).isTrue()
        assertThat(preferences.exportPreferencesForBackup()).isEmpty()
        preferences.importPreferencesFromBackup(emptyList())
        val reopened = UserPreferencesRepository(store, Json)
        assertThat(reopened.consumeUpdateNotice(101, upgradedInstall = true)).isFalse()
        assertThat(reopened.consumeUpdateNotice(104, upgradedInstall = true)).isTrue()
        assertThat(reopened.consumeUpdateNotice(104, upgradedInstall = true)).isFalse()
    }

    @Test
    fun `upgrade from a build without a saved version uses install history`(@TempDir dir: Path) = runTest {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            dir.resolve("settings.preferences_pb").toFile()
        }
        val preferences = UserPreferencesRepository(store, Json)
        assertThat(preferences.consumeUpdateNotice(100, upgradedInstall = true)).isTrue()
        assertThat(preferences.consumeUpdateNotice(100, upgradedInstall = true)).isFalse()
        assertThat(preferences.consumeUpdateNotice(99, upgradedInstall = true)).isFalse()
    }
}
