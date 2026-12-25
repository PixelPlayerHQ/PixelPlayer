package com.pixel.player.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PlaybackSpeedScopeTest {

    @Test
    fun `a song's own speed does not carry over to the next song`() {
        val scope = PlaybackSpeedScope()

        val songSpeed = scope.setCurrentSongOnlyEnabled(enabled = true, currentSongId = "song-a", currentSpeed = 1.35f)
        val nextSongSpeed = scope.onCurrentSongChanged("song-b")

        assertThat(songSpeed).isEqualTo(1.35f)
        assertThat(nextSongSpeed).isNull()
        // Speed changes on the next song go to the default speed.
        assertThat(scope.onSpeedChanged("song-b", 1.5f)).isFalse()
    }

    @Test
    fun `a song gets its own speed back when it plays again`() {
        val scope = PlaybackSpeedScope()

        scope.setCurrentSongOnlyEnabled(enabled = true, currentSongId = "song-a", currentSpeed = 1.6f)
        scope.onCurrentSongChanged("song-b")

        assertThat(scope.onCurrentSongChanged("song-a")).isEqualTo(1.6f)
        assertThat(scope.onSpeedChanged("song-a", 1.7f)).isTrue()
    }

    @Test
    fun `turning this song only off forgets the song's speed`() {
        val scope = PlaybackSpeedScope()

        scope.setCurrentSongOnlyEnabled(enabled = true, currentSongId = "song-a", currentSpeed = 1.4f)
        val songSpeed = scope.setCurrentSongOnlyEnabled(enabled = false, currentSongId = "song-a", currentSpeed = 1.4f)
        scope.onCurrentSongChanged("song-b")

        assertThat(songSpeed).isNull()
        assertThat(scope.onCurrentSongChanged("song-a")).isNull()
        assertThat(scope.onSpeedChanged("song-a", 1.2f)).isFalse()
    }

    @Test
    fun `speed changes while the song plays update its saved speed`() {
        val scope = PlaybackSpeedScope()

        scope.setCurrentSongOnlyEnabled(enabled = true, currentSongId = "song-a", currentSpeed = 1.25f)
        assertThat(scope.onSpeedChanged("song-a", 1.75f)).isTrue()
        scope.onCurrentSongChanged("song-b")

        assertThat(scope.onCurrentSongChanged("song-a")).isEqualTo(1.75f)
    }

    @Test
    fun `nothing is saved without a playing song`() {
        val scope = PlaybackSpeedScope()

        assertThat(scope.setCurrentSongOnlyEnabled(enabled = true, currentSongId = null, currentSpeed = 1.5f)).isNull()
        assertThat(scope.onSpeedChanged(null, 1.5f)).isFalse()
    }

    @Test
    fun `reconciling from service restores active per-song speed after ViewModel recreation`() {
        val scope = PlaybackSpeedScope()

        val synced = scope.syncFromService(
            serviceSongId = "song-a",
            serviceSpeed = 1.5f,
            currentSongId = "song-a",
        )

        assertThat(synced).isEqualTo(1.5f)
        // Subsequent slider changes edit the song's override rather than being ignored.
        assertThat(scope.onSpeedChanged("song-a", 1.75f)).isTrue()

        val cleared = scope.syncFromService(
            serviceSongId = null,
            serviceSpeed = null,
            currentSongId = "song-a",
        )
        assertThat(cleared).isNull()
        assertThat(scope.onSpeedChanged("song-a", 1.25f)).isFalse()
    }

    @Test
    fun `the service moving on to another song keeps the saved speed`() {
        val scope = PlaybackSpeedScope()
        scope.setCurrentSongOnlyEnabled(enabled = true, currentSongId = "song-a", currentSpeed = 0.75f)

        // The service drops its override before this side learns that song-b plays.
        scope.syncFromService(serviceSongId = null, serviceSpeed = null, currentSongId = "song-a")
        assertThat(scope.onCurrentSongChanged("song-b")).isNull()

        assertThat(scope.onCurrentSongChanged("song-a")).isEqualTo(0.75f)
    }

    @Test
    fun `a speed turned off elsewhere is not sent again when the song comes back`() {
        val scope = PlaybackSpeedScope()
        scope.syncFromService(serviceSongId = "song-a", serviceSpeed = 0.75f, currentSongId = "song-a")

        scope.syncFromService(serviceSongId = "song-a", serviceSpeed = null, currentSongId = "song-a")
        scope.onCurrentSongChanged("song-b")

        assertThat(scope.onCurrentSongChanged("song-a")).isNull()
    }
}
