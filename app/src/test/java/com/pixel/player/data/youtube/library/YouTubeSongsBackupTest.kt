package com.pixel.player.data.youtube.library

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.YouTubeTrackDao
import com.pixel.player.data.database.toEntity
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubeTrack
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.StringWriter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class YouTubeSongsBackupTest {

    private val liked = track("lllllllllll")
    private val onlySaved = track("sssssssssss")
    private val onlyPlayed = track("ppppppppppp")
    private val likedId = YouTubeIds.songId(liked.videoId)
    private val rows = listOf(liked, onlySaved, onlyPlayed).map { it.toEntity(rememberedAt = 1L) }

    private var savedIds = setOf(likedId, YouTubeIds.songId(onlySaved.videoId))
    private val restored = mutableListOf<String>()

    private val musicDao = mockk<MusicDao> {
        every { observeYouTubeSongIds() } answers { flowOf(savedIds.toList()) }
        coEvery { getStoredSongIds(any()) } answers { firstArg<List<Long>>().filter { it in savedIds } }
    }
    private val trackDao = mockk<YouTubeTrackDao> {
        coEvery { getTracks(any()) } answers { rows.filter { it.songId in firstArg<List<Long>>() } }
    }
    private val library = mockk<YouTubeLibrary>(relaxed = true) {
        coEvery { saveTracks(any()) } answers { firstArg<Collection<YouTubeTrack>>().mapTo(restored) { it.videoId } }
    }
    private val backup = YouTubeSongsBackup(musicDao, trackDao, { library })

    private fun track(videoId: String) =
        YouTubeTrack(videoId = videoId, title = "Song", artists = listOf(YouTubeArtistRef("Artist")))

    private suspend fun write(vararg sections: BackupSection): String =
        StringWriter().also { backup.write(setOf(likedId), sections.toSet(), it) }.toString()

    @Test
    fun `saved songs that no section names go along with favorites and playlists together`() = runTest {
        val both = write(BackupSection.FAVORITES, BackupSection.PLAYLISTS)

        assertThat(both).contains(liked.videoId)
        assertThat(both).contains(onlySaved.videoId)
        assertThat(both).doesNotContain(onlyPlayed.videoId)
        for (section in listOf(BackupSection.FAVORITES, BackupSection.PLAYLISTS)) {
            assertThat(write(section)).doesNotContain(onlySaved.videoId)
        }
    }

    @Test
    fun `they come back only when both are restored`() = runTest {
        val payload = write(BackupSection.FAVORITES, BackupSection.PLAYLISTS)
        savedIds = emptySet()
        var newIds = emptyList<String>()

        backup.restore(payload.reader(), setOf(likedId), setOf(BackupSection.FAVORITES)) { newIds = it }
        assertThat(restored).containsExactly(liked.videoId)
        assertThat(newIds).containsExactly("$likedId")

        restored.clear()
        // Even when neither section names a song.
        backup.restore(payload.reader(), emptySet(), setOf(BackupSection.FAVORITES, BackupSection.PLAYLISTS)) { newIds = it }
        assertThat(restored).containsExactly(liked.videoId, onlySaved.videoId)
        assertThat(newIds).hasSize(2)
    }
}
