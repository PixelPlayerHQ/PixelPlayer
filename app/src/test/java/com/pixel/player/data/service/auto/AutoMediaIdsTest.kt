package com.pixel.player.data.service.auto

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AutoMediaIdsTest {

    @Test
    fun `every folder and browsed song survives a round trip through its media id`() {
        val nodes = listOf(
            AutoNode.Root(childLimit = null),
            AutoNode.Root(childLimit = 4),
            AutoNode.More(fromIndex = 3),
            AutoNode.Category(AutoCategory.ALBUMS),
            AutoNode.Album(42L),
            AutoNode.Artist(7L),
            AutoNode.Playlist("5f0c-uuid"),
            AutoNode.Track("101", AutoNode.Category(AutoCategory.SONGS)),
            AutoNode.Track("101", AutoNode.Category(AutoCategory.RECENT)),
            AutoNode.Track("102", AutoNode.Album(42L)),
            AutoNode.Track("103", AutoNode.Artist(7L)),
            AutoNode.Track("104", AutoNode.Playlist("5f0c-uuid")),
            AutoNode.Track("104", AutoNode.Playlist("me@home#1"), copy = 2),
            AutoNode.Part(AutoNode.Category(AutoCategory.ALBUMS), offset = 200),
            AutoNode.Part(AutoNode.Playlist("a/b 1"), offset = 400),
            AutoNode.Parts(AutoNode.Category(AutoCategory.SONGS)),
            AutoNode.Parts(AutoNode.Artist(7L)),
        )

        nodes.forEach { node ->
            assertThat(AutoMediaIds.parse(AutoMediaIds.idOf(node))).isEqualTo(node)
        }
    }

    @Test
    fun `playlist ids with separators keep folder and song apart`() {
        val playlist = AutoNode.Playlist("server/list#1 50%")
        val track = AutoNode.Track("9", playlist)

        assertThat(AutoMediaIds.parse(AutoMediaIds.idOf(playlist))).isEqualTo(playlist)
        assertThat(AutoMediaIds.parse(AutoMediaIds.idOf(track))).isEqualTo(track)
    }

    @Test
    fun `song ids containing hash stay intact after the folder separator`() {
        val trackInRecent = AutoNode.Track("ext#track#42", AutoNode.Category(AutoCategory.RECENT))
        val trackInPlaylist = AutoNode.Track("song#7", AutoNode.Playlist("p#1"))

        assertThat(AutoMediaIds.parse(AutoMediaIds.idOf(trackInRecent))).isEqualTo(trackInRecent)
        assertThat(AutoMediaIds.parse(AutoMediaIds.idOf(trackInPlaylist))).isEqualTo(trackInPlaylist)
    }

    @Test
    fun `a library song id stays a plain song with no folder`() {
        assertThat(AutoMediaIds.idOf(AutoNode.Track("55", parent = null))).isEqualTo("55")
        assertThat(AutoMediaIds.parse("55")).isEqualTo(AutoNode.Track("55", parent = null))
        assertThat(AutoMediaIds.isTreeId("55")).isFalse()
    }

    @Test
    fun `browsed songs use stable ids`() {
        assertThat(AutoMediaIds.idOf(AutoNode.Track("12", AutoNode.Album(3L)))).isEqualTo("auto/album/3#12")
        assertThat(AutoMediaIds.idOf(AutoNode.Category(AutoCategory.FAVORITES))).isEqualTo("auto/favorites")
        assertThat(AutoMediaIds.idOf(AutoNode.Root(4))).isEqualTo("auto/root/4")
    }

    @Test
    fun `malformed tree ids are rejected`() {
        listOf(
            "",
            "auto/album/abc",
            "auto/root/0",
            "auto/more/-1",
            "auto/unknown",
            "auto/playlist/",
            "auto/albums#12",
            "auto/root#12",
            "auto/album/3#",
            "auto/album/3@x#12",
            "auto/part/0/auto/songs",
            "auto/part/200/auto/root",
            "auto/part/200/auto/part/200/auto/songs",
            "auto/parts/12",
        ).forEach { mediaId ->
            assertThat(AutoMediaIds.parse(mediaId)).isNull()
        }
    }
}
