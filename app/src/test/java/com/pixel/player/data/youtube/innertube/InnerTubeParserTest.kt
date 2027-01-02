package com.pixel.player.data.youtube.innertube

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeAlbum
import com.pixel.player.data.youtube.model.YouTubeAlbumRef
import com.pixel.player.data.youtube.model.YouTubeArtist
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubePlaylist
import com.pixel.player.data.youtube.model.YouTubeSearchFilter
import com.pixel.player.data.youtube.model.YouTubeTrack
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** Reads answers of music.youtube.com from January 2027, shortened to a few items per list. */
class InnerTubeParserTest {

    @Test
    fun `search for everything has a top result and mixed items`() {
        val page = InnerTubeParser.search(fixture("search_all"), YouTubeSearchFilter.ALL)

        val top = page.topResult as YouTubeTrack
        assertThat(top.videoId).isEqualTo("H58vbez_m4E")
        assertThat(top.title).isEqualTo("Not Like Us")
        assertThat(top.artists).containsExactly(KENDRICK)
        assertThat(top.durationMs).isEqualTo(355_000)
        assertThat(top.isVideo).isTrue()

        val song = page.items.filterIsInstance<YouTubeTrack>().first { it.videoId == "phLb_SoPBlA" }
        assertThat(song.title).isEqualTo("Not Like Us")
        assertThat(song.artists).containsExactly(KENDRICK)
        assertThat(song.isExplicit).isTrue()
        assertThat(song.isVideo).isFalse()

        val albums = page.items.filterIsInstance<YouTubeAlbum>()
        assertThat(albums.map { it.title }).contains("To Pimp A Butterfly")
        val album = albums.first { it.title == "To Pimp A Butterfly" }
        assertThat(album.browseId).isEqualTo("MPREb_3jGuGO44ziy")
        assertThat(album.artists).containsExactly(KENDRICK)
        assertThat(album.typeLabel).isEqualTo("Album")
        assertThat(album.year).isEqualTo(2015)
        assertThat(album.isExplicit).isTrue()

        assertThat(page.items.filterIsInstance<YouTubeArtist>())
            .comparingElementsUsing(ARTIST_ID).containsExactly("UCprAFmT0C6O4X0ToEXpeFTQ")
        assertThat(page.items.filterIsInstance<YouTubePlaylist>().single().browseId)
            .isEqualTo("VLPLmx7w0h_5l6GDC7Xk1xf_y0N1WcK5Nvrv")
    }

    @Test
    fun `podcasts, episodes and profiles are left out of a search`() {
        val titles = InnerTubeParser.search(fixture("search_all"), YouTubeSearchFilter.ALL).items.map { it.title }

        assertThat(titles).containsNoneOf(
            "First Time Hearing Kendrick Lamar- \"Not Like Us\"",
            "TriggerToxic",
            "Reactions and Breakdowns",
        )
    }

    @Test
    fun `songs below an artist as top result get that artist`() {
        val page = InnerTubeParser.search(fixture("search_all_artist"), YouTubeSearchFilter.ALL)

        val top = page.topResult as YouTubeArtist
        assertThat(top.title).isEqualTo("Daft Punk")
        assertThat(top.subtitle).isEqualTo("71.8M monthly audience")
        val first = page.items.first() as YouTubeTrack
        assertThat(first.videoId).isEqualTo("khnokW3Mw24")
        assertThat(first.artists).containsExactly(DAFT_PUNK)
        assertThat(first.durationMs).isEqualTo(338_000)
    }

    @Test
    fun `search for songs knows album, duration and every artist`() {
        val page = InnerTubeParser.search(fixture("search_songs"), YouTubeSearchFilter.SONGS)

        assertThat(page.topResult).isNull()
        assertThat(page.continuation).isNotNull()
        assertThat(page.items.map { it.title })
            .containsExactly("Not Like Us", "Money Trees (feat. Jay Rock)", "euphoria", "Like That").inOrder()
        val song = page.items.last() as YouTubeTrack
        assertThat(song.artists).containsExactly(
            YouTubeArtistRef("Future", "UC1_liDR4fRFJgH4HoJeV8cw"),
            YouTubeArtistRef("Metro Boomin", "UCFYaIRiUe_1hvOtXu5IiBWQ"),
            YouTubeArtistRef("Kendrick Lamar", null),
        ).inOrder()
        assertThat(song.album).isEqualTo(YouTubeAlbumRef("WE DON'T TRUST YOU", "MPREb_eihSnCHiG5y"))
        assertThat(song.durationMs).isEqualTo(268_000)
        assertThat(song.isExplicit).isTrue()
        assertThat(song.thumbnailUrl).contains("=w544-h544")
    }

    @Test
    fun `search continues`() {
        val page = InnerTubeParser.searchMore(fixture("search_songs_more"), YouTubeSearchFilter.SONGS)

        assertThat(page.items.map { it.title })
            .containsExactly("GOD.", "These Walls (feat. Bilal, Anna Wise & Thundercat)", "PRIDE.").inOrder()
        assertThat((page.items.last() as YouTubeTrack).isExplicit).isFalse()
        assertThat(page.continuation).isNotNull()
    }

    @Test
    fun `a duration is read where it is written with a dot`() {
        val page = InnerTubeParser.search(fixture("search_songs_indonesian"), YouTubeSearchFilter.SONGS)

        assertThat((page.items.single() as YouTubeTrack).durationMs).isEqualTo(275_000)
    }

    @Test
    fun `a search without results is empty`() {
        val page = InnerTubeParser.search(fixture("search_none"), YouTubeSearchFilter.ALBUMS)

        assertThat(page.items).isEmpty()
        assertThat(page.continuation).isNull()
    }

    @Test
    fun `home has shelves and continues`() {
        val home = InnerTubeParser.feed(fixture("home"))

        assertThat(home.shelves.map { it.title }).containsExactly("Song mixes", "Low key vibes").inOrder()
        val song = home.shelves[0].items.first() as YouTubeTrack
        assertThat(song.title).isEqualTo("Sebebi Yar")
        assertThat(song.artists).containsExactly(YouTubeArtistRef("BLOK3", "UCZpmeLoLLb3vmxgscRyLPgw"))
        assertThat(song.album).isEqualTo(YouTubeAlbumRef("KAYIP PERSONA", "MPREb_jaQYKnBAjG4"))
        // Its button starts a mix instead of opening a page.
        assertThat(home.shelves[0].more).isNull()
        assertThat(home.continuation).isNotNull()

        val more = InnerTubeParser.feedMore(fixture("home_more"))
        assertThat(more.shelves).hasSize(3)
        val releases = more.shelves.first { it.title == "New releases" }
        assertThat(releases.more?.browseId).isEqualTo("FEmusic_new_releases_albums")
        val single = releases.items.first { it.id == "MPREb_XKdipyT2oMR" } as YouTubeAlbum
        assertThat(single.typeLabel).isEqualTo("Single")
        assertThat(single.artists.map { it.name })
            .containsExactly("manifest", "Mobile Legends: Bang Bang").inOrder()
    }

    @Test
    fun `moods open a page of playlists`() {
        val moods = InnerTubeParser.moods(fixture("moods"))

        val chill = moods.first()
        assertThat(chill.title).isEqualTo("Chill")
        assertThat(chill.target.browseId).isEqualTo("FEmusic_moods_and_genres_category")
        assertThat(chill.target.params).isEqualTo("ggMPOg1uX1JOQWZFeDByc2Jm")
        assertThat(chill.colorArgb).isEqualTo(4288988671L.toInt())

        val page = InnerTubeParser.feed(fixture("mood"))
        assertThat(page.shelves.map { it.title })
            .containsExactly("Coffee shop blends", "Unwind + explore", "Mindfulness & meditation").inOrder()
        assertThat(page.shelves.first().items.first()).isInstanceOf(YouTubePlaylist::class.java)
        assertThat(page.shelves.first().more).isNotNull()
    }

    @Test
    fun `a grid without a title has that of its page`() {
        val shelf = InnerTubeParser.feed(fixture("discography")).shelves.single()

        assertThat(shelf.title).isEqualTo("Daft Punk")
        val album = shelf.items[1] as YouTubeAlbum
        assertThat(album.title).isEqualTo("Random Access Memories")
        assertThat(album.year).isEqualTo(2013)
        assertThat(album.artists).isEmpty()
    }

    @Test
    fun `an album gives its tracks what only its header tells`() {
        val page = InnerTubeParser.collection(fixture("album"), DISCOVERY)

        val album = page.header as YouTubeAlbum
        assertThat(album.title).isEqualTo("Discovery")
        assertThat(album.artists).containsExactly(DAFT_PUNK)
        assertThat(album.typeLabel).isEqualTo("Album")
        assertThat(album.year).isEqualTo(2001)
        val track = page.tracks[1]
        assertThat(track.title).isEqualTo("Aerodynamic")
        assertThat(track.artists).containsExactly(DAFT_PUNK)
        assertThat(track.album).isEqualTo(YouTubeAlbumRef("Discovery", DISCOVERY))
        assertThat(track.trackNumber).isEqualTo(2)
        assertThat(track.durationMs).isEqualTo(213_000)
        assertThat(track.thumbnailUrl).isEqualTo(album.thumbnailUrl)
        assertThat(page.shelves).isNotEmpty()
    }

    @Test
    fun `the videos on an album become its recordings`() {
        val page = fixture("album")
        val album = InnerTubeParser.collection(page, DISCOVERY)
        assertThat(album.tracks.all { it.isVideo }).isTrue()
        val recordingsId = checkNotNull(InnerTubeParser.recordingsId(page))
        assertThat(recordingsId).isEqualTo("VLOLAK5uy_mz6eafmqdRHSaR4IwG0ll6J6rgv0_ZpGw")

        val recordings = InnerTubeParser.collection(fixture("album_recordings"), recordingsId)
        val merged = InnerTubeParser.withRecordings(album, recordings.tracks)

        assertThat(merged.tracks.map { it.videoId })
            .containsExactly("fa5IWHDbftI", "52fNscjkST4", "Smi8vAbm_8o").inOrder()
        assertThat(merged.tracks.none { it.isVideo }).isTrue()
        assertThat(merged.tracks.map { it.trackNumber }).containsExactly(1, 2, 3).inOrder()
    }

    @Test
    fun `an explicit album is marked`() {
        val page = InnerTubeParser.collection(fixture("album_explicit"), "MPREb_3jGuGO44ziy")

        assertThat((page.header as YouTubeAlbum).isExplicit).isTrue()
        assertThat(page.tracks.all { it.isExplicit }).isTrue()
    }

    @Test
    fun `a long playlist continues`() {
        val page = InnerTubeParser.collection(fixture("playlist"), "VLOLAK5uy_lNVBcjNtiCwq-n95uoxJ-Gd4vsfMkyZNs")

        assertThat(page.header.title).isEqualTo("Top songs")
        val track = page.tracks.first()
        assertThat(track.title).isEqualTo("Instant Crush (feat. Julian Casablancas)")
        assertThat(track.artistCredit).isEqualTo("Daft Punk, Julian Casablancas")
        assertThat(track.album?.browseId).isEqualTo("MPREb_K8qWMWVqXGi")
        assertThat(track.durationMs).isEqualTo(338_000)
        assertThat(page.continuation).isNotNull()

        val more = InnerTubeParser.collectionMore(fixture("playlist_more"))
        assertThat(more.tracks.map { it.title }).containsExactly(
            "Digital Love (Boris Dlugosch Remix)",
            "Sea of Simulation",
            "Fall (Remixed by M83 VS Big Black Delta)",
        ).inOrder()
        assertThat(more.continuation).isNull()
    }

    @Test
    fun `suggestions below a playlist are not its continuation`() {
        val page = InnerTubeParser.collection(fixture("playlist_user"), "VLPLdXJrX9OsbOVq2TKvUc3xGUp2Rm8nTUVh")

        assertThat(page.header.title).isEqualTo("Best Of Daft Punk")
        assertThat((page.header as YouTubePlaylist).subtitle).startsWith("misterepicpants • ")
        assertThat(page.description).isEqualTo("The best Daft Punk songs.")
        assertThat(page.tracks.first().artists)
            .containsExactly(YouTubeArtistRef("aftkt", "UCmIyE6XwdFVAJRFsGQaNCpw"))
        assertThat(page.tracks.first().isVideo).isTrue()
        assertThat(page.continuation).isNull()
    }

    @Test
    fun `an artist has top songs and shelves`() {
        val page = InnerTubeParser.artist(fixture("artist"), "UCRr1xG_2WIDs18a6cIiCxeA")

        assertThat(page.artist.title).isEqualTo("Daft Punk")
        assertThat(page.artist.subtitle).isEqualTo("71.8M monthly audience")
        assertThat(page.artist.thumbnailUrl).contains("=w544-h544-p")
        assertThat(page.description).startsWith("Daft Punk were a French electronic music duo")
        assertThat(page.topTracks).hasSize(3)
        assertThat(page.topTracks.first().album)
            .isEqualTo(YouTubeAlbumRef("Random Access Memories", "MPREb_K8qWMWVqXGi"))
        assertThat(page.allTracks?.browseId).isEqualTo("VLOLAK5uy_lNVBcjNtiCwq-n95uoxJ-Gd4vsfMkyZNs")
        assertThat(page.shelves.map { it.title }).containsAtLeast("Albums", "Singles & EPs", "Videos").inOrder()
        val album = page.shelves.first { it.title == "Albums" }.items.single() as YouTubeAlbum
        assertThat(album.year).isEqualTo(2023)
        assertThat(album.typeLabel).isNull()
    }

    @Test
    fun `a station starts with its song and never ends`() {
        val page = InnerTubeParser.radio(fixture("radio"))

        val seed = page.tracks.first()
        assertThat(seed.videoId).isEqualTo("PvM79DJ2PmM")
        assertThat(seed.title).isEqualTo("The Less I Know The Better")
        assertThat(seed.artists).containsExactly(YouTubeArtistRef("Tame Impala", "UCGz-eguN8tcic5kUG4s1ZgA"))
        assertThat(seed.album).isEqualTo(YouTubeAlbumRef("Currents", "MPREb_AjwAqo5hI0U"))
        assertThat(seed.durationMs).isEqualTo(217_000)
        assertThat(seed.isExplicit).isTrue()
        assertThat(page.continuation).isNotNull()

        val more = InnerTubeParser.radioMore(fixture("radio_more"))
        assertThat(more.tracks[1].artistCredit).isEqualTo("Kendrick Lamar, SZA")
        assertThat(more.continuation).isNotNull()
    }

    @Test
    fun `what does not exist is unavailable`() {
        assertThat(problem { InnerTubeParser.collection(fixture("not_found"), "MPREb_xxxxxxxxxxx") })
            .isEqualTo(YouTubeProblem.UNAVAILABLE)
        assertThat(problem { InnerTubeParser.radio(fixture("radio_unknown_video")) })
            .isEqualTo(YouTubeProblem.UNAVAILABLE)
    }

    @Test
    fun `a page of unknown parts has changed`() {
        val renamed = JsonObject(
            Json.parseToJsonElement(
                resource("home").replace("musicCarouselShelfRenderer", "musicRiverShelfRenderer"),
            ) as JsonObject,
        )

        assertThat(problem { InnerTubeParser.feed(renamed) }).isEqualTo(YouTubeProblem.CHANGED)
        assertThat(problem { InnerTubeParser.moods(fixture("home")) }).isEqualTo(YouTubeProblem.CHANGED)
    }

    @Test
    fun `pictures are asked for in one size unless their address is signed`() {
        assertThat(InnerTubeParser.largeSquare("https://lh3.googleusercontent.com/abc=w1080-h450-p-l90-rj"))
            .isEqualTo("https://lh3.googleusercontent.com/abc=w544-h544-p-l90-rj")
        assertThat(InnerTubeParser.largeSquare("https://yt3.ggpht.com/abc=s1200"))
            .isEqualTo("https://yt3.ggpht.com/abc=s544")
        val still = "https://i.ytimg.com/vi/gAjR4_CbPpQ/hqdefault.jpg?sqp=-oaymwEW&rs=AMzJL3k"
        assertThat(InnerTubeParser.largeSquare(still)).isEqualTo(still)
    }

    @Test
    fun `only times are durations`() {
        assertThat(InnerTubeParser.durationMs("1:02:03")).isEqualTo(3_723_000)
        assertThat(InnerTubeParser.durationMs("۵:۳۸")).isEqualTo(338_000)
        assertThat(InnerTubeParser.durationMs("5.9M views")).isNull()
        assertThat(InnerTubeParser.durationMs("2013")).isNull()
    }

    private fun problem(block: () -> Unit): YouTubeProblem = assertThrows<YouTubeException> { block() }.problem

    private fun fixture(name: String): JsonObject = Json.parseToJsonElement(resource(name)) as JsonObject

    private fun resource(name: String): String =
        checkNotNull(javaClass.getResourceAsStream("/youtube/$name.json")).use { it.reader().readText() }

    private companion object {
        const val DISCOVERY = "MPREb_7ltM34kr0mH"
        val DAFT_PUNK = YouTubeArtistRef("Daft Punk", "UCRr1xG_2WIDs18a6cIiCxeA")
        val KENDRICK = YouTubeArtistRef("Kendrick Lamar", "UCprAFmT0C6O4X0ToEXpeFTQ")
        val ARTIST_ID = com.google.common.truth.Correspondence.transforming<YouTubeArtist, String>(
            { it!!.browseId },
            "has the id",
        )
    }
}
