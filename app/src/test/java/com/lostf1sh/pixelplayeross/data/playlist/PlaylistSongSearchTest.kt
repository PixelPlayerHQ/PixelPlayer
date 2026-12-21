package com.lostf1sh.pixelplayeross.data.playlist

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.ArtistRef
import com.lostf1sh.pixelplayeross.data.model.Song
import org.junit.jupiter.api.Test

class PlaylistSongSearchTest {

    private val halo = song("1", title = "Halo", artist = "Beyoncé", album = "I Am... Sasha Fierce")
    private val crazy = song("2", title = "Crazy in Love", artist = "Beyoncé", album = "Dangerously in Love")
    private val yellow = song("3", title = "Yellow", artist = "Coldplay", album = "Parachutes")
    private val songs = listOf(halo, crazy, yellow)

    private fun search(query: String) =
        PlaylistSongSearch.filter(songs, query, PlaylistSongSearch::haystackOf)

    @Test
    fun everyWordMustMatchAcrossTitleArtistAndAlbum() {
        assertThat(search("love beyonce")).containsExactly(crazy)
        assertThat(search("beyonce parachutes")).isEmpty()
        assertThat(search("coldplay yellow")).containsExactly(yellow)
    }

    @Test
    fun matchingIgnoresCaseAccentsAndWordOrder() {
        assertThat(search("BEYONCÉ")).containsExactly(halo, crazy).inOrder()
        assertThat(search("  fierce   halo ")).containsExactly(halo)
    }

    @Test
    fun wordsMatchInsideLongerWords() {
        assertThat(search("dang")).containsExactly(crazy)
    }

    @Test
    fun blankQueryKeepsEverySongInOrder() {
        assertThat(search("   ")).containsExactly(halo, crazy, yellow).inOrder()
    }

    @Test
    fun multipleArtistsAreSearchable() {
        val duet = Song.emptySong().copy(
            id = "4",
            title = "Duet",
            artists = listOf(
                ArtistRef(id = 1L, name = "Alpha", isPrimary = true),
                ArtistRef(id = 2L, name = "Beta", isPrimary = false),
            ),
        )
        assertThat(PlaylistSongSearch.filter(listOf(duet, yellow), "beta", PlaylistSongSearch::haystackOf))
            .containsExactly(duet)
    }

    private fun song(id: String, title: String, artist: String, album: String): Song =
        Song.emptySong().copy(id = id, title = title, artist = artist, album = album)
}
