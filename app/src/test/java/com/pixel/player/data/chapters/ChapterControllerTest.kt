package com.pixel.player.data.chapters

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.service.player.DualPlayerEngine
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.slot
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class ChapterControllerTest {

    /** A playing player at a position the test sets. */
    private class FakePlayer(var item: MediaItem) {
        var positionMs = 0L
        var isPlaying = true
        private val listener = slot<Player.Listener>()
        val player = mockk<Player>(relaxed = true).also { player ->
            every { player.addListener(capture(listener)) } just runs
            every { player.currentMediaItem } answers { item }
            every { player.currentPosition } answers { positionMs }
            every { player.duration } returns 180_000L
            every { player.isPlaying } answers { isPlaying }
            every { player.currentTracks } returns Tracks.EMPTY
            every { player.playbackParameters } returns PlaybackParameters.DEFAULT
        }

        fun start(next: MediaItem, tracks: Tracks) {
            item = next
            positionMs = 0L
            listener.captured.onMediaItemTransition(next, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
            listener.captured.onTracksChanged(tracks)
        }

        fun seekTo(targetMs: Long) {
            val from = info()
            positionMs = targetMs
            listener.captured.onPositionDiscontinuity(from, info(), Player.DISCONTINUITY_REASON_SEEK)
        }

        private fun info() = Player.PositionInfo(null, 0, item, null, 0, positionMs, positionMs, -1, -1)
    }

    private class Rig(testScope: TestScope) {
        val player = FakePlayer(song("before"))
        val areSkipped = MutableStateFlow(true)
        val mp4Reader = mockk<Mp4ChapterReader>()
        val controller = ChapterController(
            engine = mockk<DualPlayerEngine>(relaxed = true) {
                every { presentedPlayer } returns player.player
            },
            userPreferencesRepository = mockk<UserPreferencesRepository> {
                every { chapterSkipEnabledFlow } returns areSkipped
            },
            mp4Reader = mp4Reader
        )

        init {
            controller.attach(testScope.backgroundScope)
            testScope.runCurrent()
        }

        suspend fun shown(): SongChapters = controller.chapters.first { it != null }!!
    }

    @Test
    fun `the next chapter becomes the current one when playback reaches it`() = runTest {
        val rig = Rig(this)
        rig.player.start(song("show"), taggedTracks)
        assertThat(rig.shown().current?.title).isEqualTo("One")

        rig.player.positionMs = 59_000L
        advanceTimeBy(2_001)
        assertThat(rig.shown().current?.title).isEqualTo("One")

        rig.player.positionMs = 60_000L
        advanceTimeBy(1_001)
        assertThat(rig.shown().current?.title).isEqualTo("Two")
    }

    @Test
    fun `a seek shows the chapter there at once, also while paused`() = runTest {
        val rig = Rig(this)
        rig.player.isPlaying = false
        rig.player.start(song("show"), taggedTracks)
        rig.shown()

        rig.player.seekTo(125_000L)
        assertThat(rig.shown().current?.title).isEqualTo("Three")
        rig.player.seekTo(5_000L)
        assertThat(rig.shown().current?.title).isEqualTo("One")
    }

    @Test
    fun `another song drops the chapters before it is loaded`() = runTest {
        val rig = Rig(this)
        rig.player.start(song("show"), taggedTracks)
        rig.shown()

        rig.player.start(song("plain"), Tracks.EMPTY)

        assertThat(rig.controller.chapters.value).isNull()
        assertThat(rig.controller.chaptersOf("show")).isNull()
    }

    @Test
    fun `only an MP4 file is opened to look for chapters`() = runTest {
        val rig = Rig(this)
        coEvery { rig.mp4Reader.read(any()) } returns listOf(SongChapter(90_000, "B"), SongChapter(0, "A"))

        rig.player.start(song("mp3"), tracks(MimeTypes.AUDIO_MPEG))
        runCurrent()
        coVerify(exactly = 0) { rig.mp4Reader.read(any()) }

        rig.player.start(song("book"), tracks(MimeTypes.AUDIO_MP4))
        assertThat(rig.shown().chapters.map { it.title }).containsExactly("A", "B").inOrder()
    }

    @Test
    fun `a track of a CUE sheet does not show the chapters of the whole image`() = runTest {
        val rig = Rig(this)
        val track = song("track").buildUpon()
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(60_000).build())
            .build()

        rig.player.start(track, taggedTracks)
        runCurrent()

        assertThat(rig.controller.chapters.value).isNull()
    }

    @Test
    fun `turning the setting off reaches the playing song`() = runTest {
        val rig = Rig(this)
        rig.player.start(song("show"), taggedTracks)
        assertThat(rig.shown().hasNext).isTrue()

        rig.areSkipped.value = false
        runCurrent()

        assertThat(rig.shown().hasNext).isFalse()
        assertThat(rig.shown().current?.title).isEqualTo("One")
    }

    private val taggedTracks = tracks(
        MimeTypes.AUDIO_OGG,
        Metadata(
            VorbisComment("CHAPTER000", "00:00:00.000"), VorbisComment("CHAPTER000NAME", "One"),
            VorbisComment("CHAPTER001", "00:01:00.000"), VorbisComment("CHAPTER001NAME", "Two"),
            VorbisComment("CHAPTER002", "00:02:00.000"), VorbisComment("CHAPTER002NAME", "Three")
        )
    )

    private fun tracks(container: String, metadata: Metadata? = null): Tracks {
        val format = Format.Builder()
            .setContainerMimeType(container)
            .setSampleMimeType(MimeTypes.AUDIO_OPUS)
            .setMetadata(metadata)
            .build()
        return Tracks(
            listOf(Tracks.Group(TrackGroup(format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(true)))
        )
    }

    private companion object {
        fun song(id: String): MediaItem = MediaItem.Builder().setMediaId(id).build()
    }
}
