package com.pixel.player.data.keepplaying

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.DailyMixManager
import com.pixel.player.data.DailyMixManager.SongEngagementStats
import com.pixel.player.data.database.NavidromeSongEntity
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeRepository
import com.pixel.player.data.navidrome.NavidromeSongRef
import com.pixel.player.data.navidrome.NavidromeSongUri
import com.pixel.player.data.navidrome.model.NavidromeSong
import com.pixel.player.data.playlist.NlpPlaylistGenerator
import com.pixel.player.data.preferences.MixExclusions
import com.pixel.player.data.preferences.MixPreferences
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeRadio
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class KeepPlayingEngineTest {

    private fun local(id: String) = Song.emptySong().copy(id = id, title = "Local $id")
    private fun cloud(id: String) = Song.emptySong().copy(
        id = "nd-$id", title = "Cloud $id", navidromeId = id, contentUriString = NavidromeSongUri.build(ACCOUNT, id),
    )

    private val musicRepository = mockk<MusicRepository>()
    private val preferences = mockk<UserPreferencesRepository>()
    private val navidromeRepository = mockk<NavidromeRepository>()
    private val navidromeAccounts = mockk<NavidromeAccounts>()
    private val subsonic = mockk<SubsonicRadioSource>()
    private val nlp = mockk<NlpPlaylistGenerator>()
    private val dailyMix = mockk<DailyMixManager>()
    private var excludedFromMixes = MixExclusions()
    private val mixPreferences = mockk<MixPreferences> {
        coEvery { mixExclusions() } answers { excludedFromMixes }
    }

    private val youTubeRadio = mockk<YouTubeRadio>()

    /** Server suggestions by Subsonic id, in the server's order. */
    private var serverIds = emptyList<String>()

    private fun engine(
        library: List<Song>,
        filter: StorageFilter = StorageFilter.ALL,
        loggedIn: Boolean = true,
        engagements: Map<String, SongEngagementStats> = emptyMap(),
    ): KeepPlayingEngine {
        coEvery { musicRepository.getAllSongsOnce() } returns library
        every { preferences.hideLocalMediaFlow } returns flowOf(false)
        every { preferences.lastStorageFilterFlow } returns flowOf(filter)
        every { navidromeAccounts.forSong(any()) } returns navidromeRepository.takeIf { loggedIn }
        every { navidromeAccounts.accountIdOf(any()) } answers { firstArg<NavidromeSongRef>().accountId }
        every { navidromeRepository.accountId } returns ACCOUNT
        every { navidromeRepository.api } returns mockk()
        coEvery { navidromeRepository.cachedSong(any()) } returns mockk<NavidromeSongEntity> {
            every { artistId } returns "artist-1"
            every { genre } returns "Rock"
        }
        val accept = slot<(NavidromeSong) -> Boolean>()
        coEvery { subsonic.similarTo(any(), any(), capture(accept), any(), any()) } answers {
            serverIds.map { SubsonicRadioPick(NavidromeSong.empty().copy(id = it), isSimilar = true) }
                .filter { accept.captured(it.song) }
        }
        val eligible = slot<(Song) -> Boolean>()
        val count = slot<Int>()
        coEvery { nlp.similarSongs(any(), any(), any(), capture(count), capture(eligible)) } answers {
            library.filter { eligible.captured(it) }.take(count.captured)
        }
        coEvery { dailyMix.getAllEngagementStats() } returns engagements
        return KeepPlayingEngine(
            musicRepository, preferences, { navidromeAccounts }, subsonic, nlp, dailyMix, mixPreferences, { youTubeRadio },
        )
    }

    @Test
    fun `songs and albums excluded from mixes are never added but still seed`() = runTest {
        val library = listOf(
            local("seed"), local("excluded"), local("l1"), local("album").copy(albumId = 7L), local("l2"),
        )
        excludedFromMixes = MixExclusions(songIds = setOf("seed", "excluded"), albumIds = setOf(7L))

        val result = engine(library).continuationFor(listOf("seed"), excludedIds = setOf("seed"), count = 5)

        assertThat(result.map { it.song.id }).containsExactly("l1", "l2").inOrder()
        coVerify { nlp.similarSongs(library, match { "seed" in it }, any(), any(), any()) }
    }

    @Test
    fun `a library that shows downloaded songs continues with downloaded songs only`() = runTest {
        val library = listOf("10", "11", "12").map { id -> cloud(id).copy(id = id) }
        serverIds = listOf("11", "12")
        coEvery { musicRepository.getSongIdsSorted(any(), StorageFilter.DOWNLOADED) } returns listOf(10L, 12L)

        val result = engine(library, filter = StorageFilter.DOWNLOADED)
            .continuationFor(listOf("10"), excludedIds = setOf("10"), count = 5)

        assertThat(result.map { it.song.id }).containsExactly("12")
    }

    @Test
    fun `the server's copies of queued songs are skipped`() = runTest {
        fun Song.track(title: String) = copy(title = title, artist = "Queen", duration = 200_000L)
        val library = listOf(cloud("seed").track("Innuendo"), cloud("deluxe").track("Innuendo"), cloud("b").track("Breakthru"))
        serverIds = listOf("deluxe", "b")

        val result = engine(library).continuationFor(listOf("nd-seed"), excludedIds = setOf("nd-seed"), count = 5)

        assertThat(result.map { it.song.id }).containsExactly("nd-b")
    }

    @Test
    fun `server picks excluded from mixes are skipped`() = runTest {
        val library = listOf(cloud("seed"), cloud("a"), cloud("b"))
        serverIds = listOf("a", "b")
        excludedFromMixes = MixExclusions(songIds = setOf("nd-a"))

        val result = engine(library).continuationFor(listOf("nd-seed"), excludedIds = setOf("nd-seed"), count = 2)

        assertThat(result.map { it.song.id }).containsExactly("nd-b")
    }

    @Test
    fun `a queue ending with a local song continues with local songs only`() = runTest {
        val library = listOf(cloud("c1"), local("l1"), local("l2"), cloud("c2"), local("l3"))

        val result = engine(library).continuationFor(listOf("nd-c1", "l1"), excludedIds = setOf("l1"), count = 5)

        assertThat(result.map { it.song.id }).containsExactly("l2", "l3")
        coVerify(exactly = 0) { subsonic.similarTo(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a Navidrome song continues with the server's picks that are in the library`() = runTest {
        val library = listOf(cloud("seed"), cloud("a"), cloud("b"), cloud("queued"), local("l1"))
        serverIds = listOf("missing", "queued", "b", "a")

        val result = engine(library).continuationFor(listOf("nd-seed"), excludedIds = setOf("nd-seed", "nd-queued"), count = 2)

        assertThat(result.map { it.song.id }).containsExactly("nd-b", "nd-a").inOrder()
    }

    @Test
    fun `the offline engine tops up Navidrome songs and recently played ones come last`() = runTest {
        val now = System.currentTimeMillis()
        val library = listOf(cloud("seed"), cloud("recent"), cloud("fresh"), cloud("offline"), local("l1"))
        serverIds = listOf("recent", "fresh")

        val result = engine(
            library,
            engagements = mapOf("nd-recent" to SongEngagementStats(lastPlayedTimestamp = now - 60_000)),
        ).continuationFor(listOf("nd-seed"), excludedIds = setOf("nd-seed"), count = 3)

        assertThat(result.map { it.song.id }).containsExactly("nd-fresh", "nd-offline", "nd-recent").inOrder()
    }

    @Test
    fun `signed out of the server the synced library still keeps Navidrome queues going`() = runTest {
        val library = listOf(cloud("seed"), cloud("a"), local("l1"))

        val result = engine(library, loggedIn = false).continuationFor(listOf("nd-seed"), setOf("nd-seed"), 5)

        assertThat(result.map { it.song.id }).containsExactly("nd-a")
        coVerify(exactly = 0) { subsonic.similarTo(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `a local queue does not continue with songs saved from YouTube Music`() = runTest {
        val saved = local("saved").copy(contentUriString = YouTubeIds.songUri("dQw4w9WgXcQ"))

        val result = engine(listOf(local("l1"), saved, local("l2"))).continuationFor(listOf("l1"), setOf("l1"), 5)

        assertThat(result.map { it.song.id }).containsExactly("l2")
    }

    @Test
    fun `a YouTube Music continuation leaves out what is excluded from mixes`() = runTest {
        val tail = local("tail")
        excludedFromMixes = MixExclusions(songIds = setOf("a"))
        coEvery { youTubeRadio.continueAfter(tail, setOf("tail"), 5) } returns listOf(local("a"), local("b"))

        val result = engine(emptyList()).youTubeContinuationFor(tail, setOf("tail"), 5)

        assertThat(result.map { it.song.id }).containsExactly("b")
    }

    @Test
    fun `nothing is added when the storage filter hides the queue's source`() = runTest {
        val library = listOf(cloud("seed"), cloud("a"))
        serverIds = listOf("a")

        val result = engine(library, filter = StorageFilter.OFFLINE).continuationFor(listOf("nd-seed"), setOf("nd-seed"), 5)

        assertThat(result).isEmpty()
    }

    private companion object {
        const val ACCOUNT = "0123456789abcdef"
    }
}
