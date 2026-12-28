package com.pixel.player.data.repository

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SearchFilterType
import com.pixel.player.data.model.SearchFilterType.ALBUMS
import com.pixel.player.data.model.SearchFilterType.ARTISTS
import com.pixel.player.data.model.SearchFilterType.PLAYLISTS
import com.pixel.player.data.model.SearchFilterType.SONGS
import com.pixel.player.data.model.SearchResultItem
import com.pixel.player.data.model.Song
import org.junit.jupiter.api.Test

class SearchSectionOrderTest {

    private fun song(title: String, artist: String, vararg guests: String) = SearchResultItem.SongItem(
        Song.emptySong().copy(title = title, artist = artist, artists = guests.map { ArtistRef(id = 1L, name = it) })
    )

    private fun album(title: String, artist: String) = SearchResultItem.AlbumItem(
        Album(1L, title, artist, year = 0, dateAdded = 0L, albumArtUriString = null, songCount = 1)
    )

    private fun artist(name: String) = SearchResultItem.ArtistItem(Artist(1L, name, songCount = 1))

    private fun playlist(name: String) =
        SearchResultItem.PlaylistItem(Playlist(id = name, name = name, songIds = emptyList()))

    private fun order(
        text: String,
        songs: List<SearchResultItem> = emptyList(),
        albums: List<SearchResultItem> = emptyList(),
        artists: List<SearchResultItem> = emptyList(),
        playlists: List<SearchResultItem> = emptyList()
    ): List<SearchFilterType> = searchSectionOrder(
        text, mapOf(SONGS to songs, ALBUMS to albums, ARTISTS to artists, PLAYLISTS to playlists)
    )

    @Test
    fun `the name of an artist brings up the artist before the songs and albums found by it`() {
        assertThat(
            order(
                "michael jackson",
                songs = listOf(song("Beat It", "Michael Jackson"), song("State of Shock", "The Jacksons", "Michael Jackson")),
                albums = listOf(album("Thriller", "Michael Jackson")),
                artists = listOf(artist("Michael Jackson"))
            )
        ).containsExactly(ARTISTS, SONGS, ALBUMS, PLAYLISTS).inOrder()
    }

    @Test
    fun `a title brings up songs, the name of an album the album`() {
        assertThat(
            order("summer", songs = listOf(song("Summer", "A")), artists = listOf(artist("Summer Walker"))).first()
        ).isEqualTo(SONGS)
        assertThat(
            order("thriller", songs = listOf(song("Thriller Night", "A")), albums = listOf(album("Thriller", "B"))).first()
        ).isEqualTo(ALBUMS)
    }

    @Test
    fun `any result of a section can bring it up`() {
        assertThat(
            order("gym", songs = listOf(song("Gymnastics", "A")), playlists = listOf(playlist("My gym"), playlist("Gym"))).first()
        ).isEqualTo(PLAYLISTS)
    }

    @Test
    fun `equal matches keep songs, albums, artists and playlists in this order`() {
        assertThat(
            order(
                "queen",
                songs = listOf(song("Queen", "A")),
                albums = listOf(album("Queen", "Queen")),
                artists = listOf(artist("Queen")),
                playlists = listOf(playlist("queen"))
            )
        ).containsExactly(SONGS, ALBUMS, ARTISTS, PLAYLISTS).inOrder()
    }

    @Test
    fun `a song found by its title and artist together counts as a match`() {
        assertThat(
            order(
                "queen bohemian",
                songs = listOf(song("Bohemian Rhapsody", "Queen")),
                artists = listOf(artist("The Bohemian Queens"))
            ).first()
        ).isEqualTo(SONGS)
    }

    @Test
    fun `accents do not lower a match, and sections without results come last`() {
        assertThat(order("beyonce", songs = listOf(song("Beyonce Song", "A")), artists = listOf(artist("Beyoncé"))))
            .containsExactly(ARTISTS, SONGS, ALBUMS, PLAYLISTS).inOrder()
    }
}
