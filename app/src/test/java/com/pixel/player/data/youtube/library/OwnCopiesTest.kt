package com.pixel.player.data.youtube.library

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.model.YouTubeAlbumRef
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubeTrack
import org.junit.jupiter.api.Test

class OwnCopiesTest {

    private fun track(
        title: String,
        vararg artists: String = arrayOf("Artist"),
        album: String? = null,
        durationMs: Long = 200_000,
        isVideo: Boolean = false,
        videoId: String = "aaaaaaaaaaa"
    ) = YouTubeTrack(
        videoId = videoId,
        title = title,
        artists = artists.map { YouTubeArtistRef(it) },
        album = album?.let { YouTubeAlbumRef(it, "MPREb_$it") },
        durationMs = durationMs,
        isVideo = isVideo
    )

    private fun file(
        title: String,
        artist: String = "Artist",
        album: String = "",
        durationMs: Long = 200_000,
        id: String = "1",
        artists: List<String> = emptyList()
    ) = Song.emptySong().copy(
        id = id,
        title = title,
        artist = artist,
        artists = artists.mapIndexed { index, name -> ArtistRef(index.toLong(), name, index == 0) },
        album = album,
        duration = durationMs
    )

    private fun isCopy(track: YouTubeTrack, file: Song) = OwnCopies.find(listOf(track), listOf(file)).isNotEmpty()

    @Test
    fun `titles of one recording match however they are decorated`() {
        listOf(
            "Bohemian Rhapsody" to "bohemian rhapsody",
            "Bohemian Rhapsody (Official Video)" to "Bohemian Rhapsody",
            "Bohemian Rhapsody (Official Video Remastered)" to "Bohemian Rhapsody - Remastered 2011",
            "Bohemian Rhapsody (2011 Remaster)" to "Bohemian Rhapsody [Remastered 2011]",
            "Come Together (Remastered 2009)" to "Come Together - 2009 Digital Remaster",
            "Blinding Lights (Official Audio)" to "Blinding Lights",
            "Blinding Lights (Official Music Video) [4K]" to "Blinding Lights",
            "Blinding Lights | Official Video" to "Blinding Lights",
            "Blinding Lights Official Video" to "Blinding Lights",
            "Blinding Lights [HD]" to "Blinding Lights (Explicit)",
            "Blinding Lights (Lyric Video)" to "Blinding Lights (Visualizer)",
            "Blinding Lights (Official M/V)" to "Blinding Lights",
            "We Found Love (feat. Calvin Harris)" to "We Found Love",
            "We Found Love" to "We Found Love ft. Calvin Harris",
            "We Found Love [Featuring Calvin Harris]" to "We Found Love feat. Calvin Harris (Official Video)",
            "STAY (with Justin Bieber)" to "Stay",
            "Mr. Brightside" to "Mr Brightside",
            "Don’t Stop Me Now" to "Don't Stop Me Now",
            "Dont Stop Me Now" to "Don't Stop Me Now",
            "Déjà Vu" to "Deja Vu",
            "Jóga" to "JOGA",
            "Rock & Roll" to "Rock and Roll",
            "Another Brick in the Wall, Pt. 2" to "Another Brick in the Wall (Part 2)",
            "(I Can't Get No) Satisfaction - Mono" to "(I Can't Get No) Satisfaction (Mono Version)",
            "Ob-La-Di, Ob-La-Da - Remastered 2009" to "Ob-La-Di, Ob-La-Da",
            "Let It Go (From \"Frozen\")" to "Let It Go",
            "Let It Go - From \"Frozen\"/Soundtrack Version" to "Let It Go",
            "Strobe (Original Mix)" to "Strobe",
            "Paranoid (Album Version)" to "Paranoid",
            "Time (50th Anniversary Edition)" to "Time",
            "Группа крови (Официальный клип)" to "Группа крови",
            "夜に駆ける (公式)" to "夜に駆ける",
            "About a Girl (Live)" to "About a Girl - Live",
            "Layla (Acoustic)" to "Layla (Acoustic Version)",
            "Levels (Skrillex Remix)" to "Levels [Skrillex Remix]",
            "Levels - Remix by Skrillex" to "Levels (Skrillex Remix)",
            "Chasing Cars (Sped Up)" to "Chasing Cars - Sped Up Version",
            "Live and Let Die" to "Live And Let Die (Remastered)",
            "Live Forever" to "Live Forever (Official Video)",
            "?" to "?",
        ).forEach { (remote, local) ->
            assertWithMessage("$remote = $local").that(isCopy(track(remote), file(local))).isTrue()
            assertWithMessage("$local = $remote").that(isCopy(track(local), file(remote))).isTrue()
        }
    }

    @Test
    fun `other recordings of a song and other songs never match`() {
        listOf(
            "Wonderwall (Live)" to "Wonderwall",
            "Wonderwall - Live at Knebworth" to "Wonderwall",
            "Wonderwall (Live at Knebworth)" to "Wonderwall (Live at Wembley)",
            "Wonderwall (Remastered) [Live]" to "Wonderwall (Remastered)",
            "Wonderwall (feat. Liam) (Live)" to "Wonderwall (feat. Liam)",
            "Wonderwall Live" to "Wonderwall",
            "Wonderwall (Ao Vivo)" to "Wonderwall",
            "Wonderwall (концерт)" to "Wonderwall",
            "Levels (Skrillex Remix)" to "Levels",
            "Levels (Skrillex Remix)" to "Levels (Cazzette Remix)",
            "Levels (Radio Edit)" to "Levels",
            "Levels (Extended Mix)" to "Levels (Radio Edit)",
            "Levels (Extended Mix)" to "Levels (Original Mix)",
            "Layla (Acoustic)" to "Layla",
            "Layla (Unplugged)" to "Layla",
            "Layla (Instrumental)" to "Layla",
            "Layla (Karaoke Version)" to "Layla",
            "Layla (Piano Cover)" to "Layla",
            "Layla (Demo)" to "Layla",
            "Chasing Cars (Sped Up)" to "Chasing Cars",
            "Chasing Cars (Slowed + Reverb)" to "Chasing Cars",
            "Chasing Cars (Nightcore)" to "Chasing Cars",
            "Forget You (Clean)" to "Forget You (Explicit)",
            "Love Story (Taylor's Version)" to "Love Story",
            "All Too Well (10 Minute Version)" to "All Too Well",
            "Another Brick in the Wall, Pt. 1" to "Another Brick in the Wall, Pt. 2",
            "Hello" to "Hello Again",
            "Time" to "Time After Time",
            "Yesterday" to "Tomorrow",
        ).forEach { (remote, local) ->
            assertWithMessage("$remote / $local").that(isCopy(track(remote), file(local))).isFalse()
            assertWithMessage("$local / $remote").that(isCopy(track(local), file(remote))).isFalse()
        }
    }

    @Test
    fun `one common artist is enough, and is needed`() {
        fun matches(remote: List<String>, file: Song) =
            isCopy(track("Under Pressure", *remote.toTypedArray()), file)

        assertThat(matches(listOf("Queen", "David Bowie"), file("Under Pressure", "Queen"))).isTrue()
        assertThat(matches(listOf("David Bowie"), file("Under Pressure", "Queen & David Bowie"))).isTrue()
        assertThat(matches(listOf("David Bowie"), file("Under Pressure", "Queen feat. David Bowie"))).isTrue()
        assertThat(matches(listOf("David Bowie"), file("Under Pressure", "Queen", artists = listOf("Queen", "David Bowie"))))
            .isTrue()
        assertThat(matches(listOf("Beatles"), file("Under Pressure", "The Beatles"))).isTrue()
        assertThat(matches(listOf("AC/DC"), file("Under Pressure", "AC-DC"))).isTrue()
        assertThat(matches(listOf("Beyoncé"), file("Under Pressure", "BEYONCE"))).isTrue()
        assertThat(matches(listOf("Simon & Garfunkel"), file("Under Pressure", "Simon and Garfunkel"))).isTrue()

        assertThat(matches(listOf("Queen"), file("Under Pressure", "Queensrÿche"))).isFalse()
        assertThat(matches(listOf("My Chemical Romance"), file("Under Pressure", "Queen"))).isFalse()
        assertThat(matches(emptyList(), file("Under Pressure", "Queen"))).isFalse()
        assertThat(matches(listOf("Unknown Artist"), file("Under Pressure", "<unknown>"))).isFalse()
        assertThat(matches(listOf("Various Artists"), file("Under Pressure", "Various Artists"))).isFalse()
    }

    @Test
    fun `a video names its artist in the title`() {
        val own = file("Bohemian Rhapsody", "Queen")

        assertThat(isCopy(track("Queen - Bohemian Rhapsody (Official Video)", "Queen Official", isVideo = true), own)).isTrue()
        assertThat(isCopy(track("Queen – Bohemian Rhapsody", "QueenVEVO", isVideo = true), own)).isTrue()
        assertThat(isCopy(track("Bohemian Rhapsody", "Queen - Topic", isVideo = true), own)).isTrue()
        // The channel of a label.
        assertThat(isCopy(track("Queen - Bohemian Rhapsody", "EMI Records", isVideo = true), own)).isTrue()
        assertThat(isCopy(track("Panic! - Bohemian Rhapsody", "EMI Records", isVideo = true), own)).isFalse()
        assertThat(isCopy(track("Queen - Bohemian Rhapsody (Live Aid)", "Queen Official", isVideo = true), own)).isFalse()
    }

    @Test
    fun `a guest's song is not the channel's own one of the same name`() {
        val session = track("Guest Band - Intro", "Host Band", isVideo = true)

        assertThat(isCopy(session, file("Intro", "Host Band"))).isFalse()
        assertThat(isCopy(session, file("Intro", "Guest Band"))).isTrue()
        assertThat(isCopy(session, file("Guest Band - Intro", "Host Band"))).isTrue()
        // One of the artists stands in front of the title.
        assertThat(isCopy(track("Queen - Under Pressure", "Queen", "David Bowie"), file("Under Pressure", "David Bowie")))
            .isTrue()
    }

    @Test
    fun `an explicit file does not replace a clean track, but an untagged file an explicit one`() {
        val explicitFile = file("Song").copy(isExplicit = true)
        val explicitTrack = track("Song").copy(isExplicit = true)

        assertThat(isCopy(track("Song"), explicitFile)).isFalse()
        assertThat(isCopy(explicitTrack, explicitFile)).isTrue()
        assertThat(isCopy(explicitTrack, file("Song"))).isTrue()
        assertThat(OwnCopies.find(listOf(track("Song")), listOf(explicitFile, file("Song", id = "2"))).values.single().id)
            .isEqualTo("2")
    }

    @Test
    fun `lengths may differ by three seconds and have to be known`() {
        assertThat(isCopy(track("Song", durationMs = 203_000), file("Song", durationMs = 200_000))).isTrue()
        assertThat(isCopy(track("Song", durationMs = 197_000), file("Song", durationMs = 200_000))).isTrue()
        assertThat(isCopy(track("Song", durationMs = 203_001), file("Song", durationMs = 200_000))).isFalse()
        // Search results don't tell the length of a song.
        assertThat(isCopy(track("Song", durationMs = 0), file("Song", durationMs = 200_000))).isTrue()
        assertThat(isCopy(track("Song", durationMs = 0).copy(isVideo = true), file("Song", durationMs = 200_000))).isFalse()
        assertThat(isCopy(track("Song", durationMs = 200_000), file("Song", durationMs = 0))).isFalse()
        assertThat(isCopy(track("Song", durationMs = 0), file("Song", durationMs = 0))).isFalse()
    }

    @Test
    fun `the album tells a concert whose tracks are called like the studio ones`() {
        val concert = file("About a Girl", album = "MTV Unplugged in New York")

        assertThat(isCopy(track("About a Girl", album = "Bleach"), concert)).isFalse()
        assertThat(isCopy(track("About a Girl"), concert)).isFalse()
        assertThat(isCopy(track("About a Girl", album = "MTV Unplugged In New York (Remastered)"), concert)).isTrue()
        assertThat(isCopy(track("About a Girl", album = "Live at Reading"), file("About a Girl", album = "Bleach"))).isFalse()
        assertThat(isCopy(track("Miss World", album = "Live Through This"), file("Miss World", album = "Live Through This")))
            .isTrue()
    }

    @Test
    fun `of several files the one from the same album wins, then the closest length`() {
        val compilation = file("Song", album = "Greatest Hits", durationMs = 200_000, id = "1")
        val album = file("Song", album = "The Album", durationMs = 202_000, id = "2")
        val other = file("Song", album = "Other", durationMs = 201_000, id = "3")
        val files = listOf(other, album, compilation)

        fun idOf(track: YouTubeTrack) = OwnCopies.find(listOf(track), files).values.single().id

        assertThat(idOf(track("Song", album = "The Album"))).isEqualTo("2")
        assertThat(idOf(track("Song", album = "Unheard of"))).isEqualTo("1")
        assertThat(idOf(track("Song"))).isEqualTo("1")
    }

    @Test
    fun `each track of a page gets its own file, and those without one are left out`() {
        val tracks = listOf(
            track("One", videoId = "ooooooooooo"),
            track("Two", videoId = "ttttttttttt"),
            track("Three (Live)", videoId = "hhhhhhhhhhh")
        )
        val files = listOf(file("Two (Remastered)", id = "2"), file("One", id = "1"), file("Three", id = "3"))

        val copies = OwnCopies.find(tracks, files).mapValues { it.value.id }

        assertThat(copies).containsExactly("ooooooooooo", "1", "ttttttttttt", "2")
    }
}
