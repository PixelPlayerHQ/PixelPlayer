package com.pixel.player.data.model

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.data.radio.RadioStation
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.youtube.YouTubeIds
import org.junit.jupiter.api.Test
import java.io.File

class SongActionsTest {

    private val appStorage = File("/data/user/0/com.pixel.player")

    private val local = song("42", "content://media/external/audio/media/42", "/storage/emulated/0/Music/a.mp3")
    private val server = song("-7", "navidrome://account/7", "/srv/music/a.mp3")
    private val station = RadioStationMedia.toSong(
        RadioStation(uuid = "st-1", name = "Groove Salad", streamUrl = "https://example.org/stream")
    )

    private val streamed = song(YouTubeIds.songId("dQw4w9WgXcQ").toString(), "youtube://dQw4w9WgXcQ", "")

    private fun song(id: String, contentUri: String, path: String) =
        Song.emptySong().copy(id = id, contentUriString = contentUri, path = path)

    @Test
    fun `a song offers what works for the place it comes from`() {
        val onServer = listOf(
            SongAction.SHARE_FILE, SongAction.DOWNLOAD, SongAction.LIKE, SongAction.ADD_TO_PLAYLIST,
            SongAction.BOOKMARK, SongAction.MIX, SongAction.FIND_ON_MUSICBRAINZ, SongAction.OPEN_LIBRARY_PAGES,
            SongAction.PIN_TO_HOME
        )
        val openedFile = listOf(
            SongAction.SHARE_FILE, SongAction.DELETE_FILE, SongAction.SET_AS_TONE, SongAction.SAVE_LYRICS_NEXT_TO_FILE
        )
        val appCopy = "${appStorage.path}/cache/external_audio/audio_5.mp3"
        val path = "/storage/emulated/0/Download/a.mp3"

        mapOf(
            local to SongAction.entries - SongAction.DOWNLOAD - SongAction.SHARE_LINK -
                SongAction.START_RADIO - SongAction.SAVE_TO_LIBRARY - SongAction.REMOVE_FROM_LIBRARY,
            server to onServer,
            server.copy(contentUriString = "jellyfin://7") to onServer,
            // Found by a server search, without a library row.
            server.copy(id = "navidrome_account:7") to listOf(SongAction.SHARE_FILE, SongAction.DOWNLOAD),
            station to listOf(SongAction.LIKE, SongAction.SHARE_LINK),
            song("external:content://chat.provider/5", "file://$appCopy", appCopy) to listOf(SongAction.SHARE_FILE),
            song("external:file://$path", "file://$path", path) to openedFile,
            song("external:content://media/external/audio/media/9", "file://$path", path) to
                openedFile + SongAction.EDIT_TAGS
        ).forEach { (song, actions) ->
            assertWithMessage(song.id).that(song.actionsIn(appStorage)).containsExactlyElementsIn(actions)
        }
    }

    @Test
    fun `a song of YouTube Music is saved or removed, and has no file to work on`() {
        val always = listOf(
            SongAction.LIKE, SongAction.ADD_TO_PLAYLIST, SongAction.BOOKMARK, SongAction.DOWNLOAD,
            SongAction.START_RADIO, SongAction.SHARE_LINK
        )
        val played = streamed.actionsIn(appStorage)
        val saved = streamed.copy(dateAdded = 1_000L).actionsIn(appStorage)

        assertThat(SongSource.of(streamed)).isEqualTo(SongSource.YOUTUBE)
        assertThat(played).containsExactlyElementsIn(always + SongAction.SAVE_TO_LIBRARY)
        assertThat(saved).containsExactlyElementsIn(
            always + SongAction.REMOVE_FROM_LIBRARY + SongAction.MIX + SongAction.FIND_ON_MUSICBRAINZ +
                SongAction.OPEN_LIBRARY_PAGES + SongAction.PIN_TO_HOME
        )
        // What the library says now counts more than what it said when the song was read.
        assertThat(streamed.actionsIn(appStorage, isSaved = true)).isEqualTo(saved)
        assertThat(SongMenuItem.START_RADIO.isOfferedFor(played)).isTrue()
        assertThat(SongMenuItem.EXCLUDE_FROM_MIX.isOfferedFor(played)).isFalse()
    }

    @Test
    fun `only local songs of a mixed selection can be edited, in their order`() {
        val second = local.copy(id = "43")

        assertThat(listOf(server, second, station, local).withEditableTags(appStorage))
            .containsExactly(second, local).inOrder()
    }

    @Test
    fun `ids of other providers and of system sounds are no library ids`() {
        assertThat(mediaStoreAudioId("content://media/external_primary/audio/media/9?x=1")).isEqualTo(9L)
        assertThat(mediaStoreAudioId("content://media/internal/audio/media/9")).isNull()
        assertThat(mediaStoreAudioId("content://com.android.providers.media.documents/document/9")).isNull()
        assertThat(mediaStoreAudioId("content://media/external/audio/albums/9")).isNull()
    }

    @Test
    fun `playlists hold library and server songs only`() {
        assertThat(listOf("42", "-7", "navidrome_account:7", "radio:st-1", "external:file:///a.mp3")
            .filter(SongSource::canBeStoredInPlaylist))
            .containsExactly("42", "-7", "navidrome_account:7")
    }

    @Test
    fun `a CUE track shares its album image but offers no action that would edit or delete it`() {
        val actions = local.copy(cueStartMs = 0L, cueEndMs = 1_000L).actionsIn(appStorage)

        assertThat(actions).contains(SongAction.SHARE_FILE)
        assertThat(actions).containsNoneOf(
            SongAction.EDIT_TAGS, SongAction.DELETE_FILE, SongAction.SET_AS_TONE
        )
        assertThat(SongMenuItem.SHARE.isOfferedFor(actions)).isTrue()
        assertThat(SongMenuItem.SHARE_CARD.isOfferedFor(actions)).isTrue()
        listOf(local, server, station).forEach { song ->
            assertWithMessage(song.id).that(SongMenuItem.SHARE.isOfferedFor(song.actionsIn(appStorage))).isTrue()
        }
    }
}
