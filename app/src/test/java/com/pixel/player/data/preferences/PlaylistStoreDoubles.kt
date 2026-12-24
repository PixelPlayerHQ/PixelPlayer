package com.pixel.player.data.preferences

import com.pixel.player.data.database.PlaylistChange
import com.pixel.player.data.database.PlaylistEdit
import com.pixel.player.data.model.Playlist
import io.mockk.coEvery

/** Makes this mock apply edits to [playlists], as the real repository does to its database. */
internal fun PlaylistPreferencesRepository.editPlaylistsIn(playlists: MutableMap<String, Playlist>) {
    fun edit(playlistId: String, change: PlaylistChange): PlaylistEdit? {
        val before = playlists[playlistId] ?: return null
        val after = change.applyTo(before) ?: return null
        playlists[playlistId] = after
        return PlaylistEdit(before, after)
    }
    coEvery { editPlaylist(any(), any(), any()) } answers { edit(firstArg(), thirdArg()) }
    coEvery { updateSongsInPlaylist(any(), any(), any()) } answers {
        val added = secondArg<List<String>>()
        val removed = thirdArg<Set<String>>()
        edit(firstArg()) { stored -> stored.copy(songIds = (stored.songIds - removed) + (added - stored.songIds.toSet())) }
    }
}
