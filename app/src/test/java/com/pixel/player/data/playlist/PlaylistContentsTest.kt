package com.pixel.player.data.playlist

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.DailyMixManager
import com.pixel.player.data.DailyMixManager.SongEngagementStats
import com.pixel.player.data.database.PlaylistChange
import com.pixel.player.data.database.PlaylistEdit
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SmartPlaylistRule
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.toPlaylistSource
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class PlaylistContentsTest {

    private val orderModes = MutableStateFlow(emptyMap<String, String>())
    private var stored: Playlist? = null
    private val playlists = mockk<PlaylistPreferencesRepository> {
        every { playlistSongOrderModesFlow } returns orderModes
        coEvery { getPlaylistOnce(any()) } answers { stored?.takeIf { it.id == firstArg() } }
        coEvery { editPlaylist(any(), any(), any()) } answers {
            val before = stored!!
            thirdArg<PlaylistChange>().applyTo(before)?.let { after ->
                stored = after
                PlaylistEdit(before, after)
            }
        }
    }
    private val library = listOf(song("1", "Cello"), song("2", "Alto"), song("3", "Bass"))
    private val music = mockk<MusicRepository> {
        coEvery { getAllSongsOnce() } returns library
        coEvery { getFavoriteSongIdsOnce() } returns emptySet()
        coEvery { getSongsByIdsOnce(any()) } answers {
            val ids = firstArg<Collection<String>>()
            library.filter { it.id in ids }
        }
    }
    private var plays = emptyMap<String, SongEngagementStats>()
    private val dailyMix = mockk<DailyMixManager> {
        coEvery { getAllEngagementStats() } answers { plays }
    }
    private val contents = PlaylistContents(playlists, music, dailyMix)

    @Test
    fun `songs come in the order the playlist's page shows them`() = runTest {
        stored = Playlist(id = "p", name = "Mix", songIds = listOf("3", "gone", "1", "2", "3"))

        assertThat(songIds("p")).containsExactly("3", "1", "2", "3").inOrder()
        orderModes.value = mapOf("p" to PLAYLIST_MANUAL_ORDER)
        assertThat(songIds("p")).containsExactly("3", "1", "2", "3").inOrder()
        orderModes.value = mapOf("p" to SortOption.SongTitleAZ.storageKey)
        assertThat(songIds("p")).containsExactly("2", "3", "3", "1").inOrder()
        assertThat(contents.songsOf("other")).isNull()
    }

    @Test
    fun `a smart playlist follows its rule, but isn't rebuilt every time it is read`() = runTest {
        stored = Playlist(
            id = "recent",
            name = "Recent",
            songIds = listOf("1"),
            source = SmartPlaylistRule.RECENTLY_PLAYED.toPlaylistSource()
        )
        plays = mapOf("2" to playedAt(20L), "3" to playedAt(30L))

        // The song picked from the list as it was shown is still in it.
        assertThat(contents.songsOf("recent", refresh = false)!!.songs.map { it.id }).containsExactly("1")
        assertThat(songIds("recent")).containsExactly("3", "2").inOrder()
        assertThat(stored!!.songIds).containsExactly("3", "2").inOrder()

        plays = plays + ("1" to playedAt(40L))
        assertThat(songIds("recent")).containsExactly("3", "2").inOrder()
        coVerify(exactly = 1) { music.getAllSongsOnce() }
    }

    private suspend fun songIds(playlistId: String) = contents.songsOf(playlistId)!!.songs.map { it.id }

    private fun playedAt(timestamp: Long) = SongEngagementStats(playCount = 1, lastPlayedTimestamp = timestamp)

    private fun song(id: String, title: String) = Song.emptySong().copy(id = id, title = title)
}
