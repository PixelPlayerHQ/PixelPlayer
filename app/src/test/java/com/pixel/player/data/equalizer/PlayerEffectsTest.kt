package com.pixel.player.data.equalizer

import android.os.Bundle
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.preferences.EqualizerPreferencesRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test

class PlayerEffectsTest {

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private class Attached(val player: Player, val effects: PlayerEffects) {
        val levels: List<Int> get() = effects.settings.value.bandLevelsDb
    }

    private val preferences = EqualizerPreferencesRepository(MemoryStore(), Json { ignoreUnknownKeys = true })
    private val manager = EqualizerManager(preferences)
    private val personalCurve = EqualizerPreset.VOCAL.bandLevels
    private val rock = EqualizerPreset.ROCK.bandLevels
    private val jazz = EqualizerPreset.JAZZ.bandLevels

    private fun attachPlayer(): Attached {
        val attached = Attached(mockk<Player>(), manager.createPlayerEffects())
        manager.attach(attached.effects, attached.player)
        return attached
    }

    private fun assign(vararg presets: Pair<String, EqualizerPreset>) =
        manager.setPlaylistAssignments(PlaylistEqAssignments(presets.associate { (id, preset) -> id to preset.name }))

    @Test
    fun `playlist preset plays inside the playlist and personal settings come back outside it`() {
        manager.setBands(personalCurve)
        assign("road-trip" to EqualizerPreset.ROCK)
        val main = attachPlayer()
        manager.present(main.player)

        manager.setPlaylist(main.effects, "road-trip")
        assertThat(main.levels).isEqualTo(rock)
        assertThat(manager.settings.value).isEqualTo(main.effects.settings.value)
        assertThat(manager.settings.value.equalizerEnabled).isTrue()
        assertThat(manager.personalSettings.value.equalizerEnabled).isFalse()
        assertThat(manager.personalSettings.value.bandLevelsDb).isEqualTo(personalCurve)

        for (outside in listOf(null, "other")) {
            manager.setPlaylist(main.effects, outside)
            assertThat(manager.playlistPreset.value).isNull()
            assertThat(manager.settings.value).isEqualTo(manager.personalSettings.value)
            assertThat(main.effects.settings.value).isEqualTo(manager.personalSettings.value)
        }

        manager.setPlaylist(main.effects, "road-trip")
        assertThat(main.levels).isEqualTo(rock)
    }

    @Test
    fun `both songs of a crossfade keep the preset of their own playlist`() {
        manager.setBands(personalCurve)
        assign("road-trip" to EqualizerPreset.ROCK, "dinner" to EqualizerPreset.JAZZ)
        val outgoing = attachPlayer()
        val incoming = attachPlayer()
        manager.setPlaylist(outgoing.effects, "road-trip")
        manager.present(outgoing.player)

        manager.setPlaylist(incoming.effects, "dinner")
        assertThat(incoming.levels).isEqualTo(jazz)
        assertThat(manager.settings.value.bandLevelsDb).isEqualTo(rock)

        manager.present(incoming.player)
        assertThat(outgoing.levels).isEqualTo(rock)
        assertThat(incoming.levels).isEqualTo(jazz)
        assertThat(manager.settings.value.bandLevelsDb).isEqualTo(jazz)

        // Leaving the preset is about what is on screen; the song fading out keeps its own.
        manager.setPlaylistPresetSuspended(true)
        assertThat(incoming.levels).isEqualTo(personalCurve)
        assertThat(outgoing.levels).isEqualTo(rock)
    }

    @Test
    fun `using personal settings lasts until the playlist is entered again`() {
        manager.setBands(personalCurve)
        assign("road-trip" to EqualizerPreset.ROCK)
        val first = attachPlayer()
        val second = attachPlayer()
        manager.setPlaylist(first.effects, "road-trip")
        manager.present(first.player)

        manager.setPlaylistPresetSuspended(true)
        assertThat(first.levels).isEqualTo(personalCurve)

        // An unrelated assignment, and the next song of the playlist on the other player.
        assign("road-trip" to EqualizerPreset.ROCK, "unrelated" to EqualizerPreset.JAZZ)
        manager.setPlaylist(second.effects, "road-trip")
        manager.present(second.player)
        manager.setPlaylist(first.effects, null)
        assertThat(manager.playlistPreset.value!!.suspended).isTrue()
        assertThat(second.levels).isEqualTo(personalCurve)

        manager.setPlaylist(second.effects, null)
        manager.setPlaylist(second.effects, "road-trip")
        assertThat(manager.playlistPreset.value!!.suspended).isFalse()
        assertThat(second.levels).isEqualTo(rock)
    }

    @Test
    fun `editing or deleting the assigned saved preset is heard while it plays`() = runTest {
        val saved = EqualizerPreset("Night", "Night", listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), isCustom = true)
        suspend fun syncAssignments() = manager.setPlaylistAssignments(preferences.playlistEqAssignmentsFlow.first())
        preferences.saveCustomPreset(saved)
        preferences.setPlaylistEqPreset("road-trip", saved.name)
        syncAssignments()
        val main = attachPlayer()
        manager.present(main.player)
        manager.setPlaylist(main.effects, "road-trip")
        assertThat(main.levels).isEqualTo(saved.bandLevels)

        preferences.updateCustomPresetBands(saved.name, List(10) { 3 })
        syncAssignments()
        assertThat(main.levels).isEqualTo(List(10) { 3 })

        preferences.deleteCustomPreset(saved.name)
        syncAssignments()
        assertThat(manager.playlistPreset.value).isNull()
        assertThat(main.effects.settings.value).isEqualTo(manager.personalSettings.value)
    }

    @Test
    fun `a preset on the player that is not presented counts as an effect until that player is gone`() {
        assign("road-trip" to EqualizerPreset.ROCK)
        val presented = attachPlayer()
        manager.present(presented.player)
        assertThat(manager.anyEffectOn.value).isFalse()

        val listener = slot<AnalyticsListener>()
        val preparing = mockk<ExoPlayer> { every { addAnalyticsListener(capture(listener)) } returns Unit }
        manager.createPlayerEffects().follow(preparing)
        listener.captured.onMediaItemTransition(mockk(), songOf("road-trip"), Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
        assertThat(manager.anyEffectOn.value).isTrue()
        assertThat(manager.settings.value.anyEnabled).isFalse()

        listener.captured.onPlayerReleased(mockk())
        assertThat(manager.anyEffectOn.value).isFalse()
    }

    private fun songOf(playlistId: String): MediaItem {
        val extras = mockk<Bundle> { every { getString(any()) } returns playlistId }
        return MediaItem.Builder()
            .setMediaId("song")
            .setMediaMetadata(MediaMetadata.Builder().setExtras(extras).build())
            .build()
    }
}
