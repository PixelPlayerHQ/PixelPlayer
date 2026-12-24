package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository

/**
 * Where an open album or artist page goes when [id] left the library: the id that all of its
 * former [songs] have now, as after a rename. Null when they are gone or went separate ways.
 */
internal suspend fun MusicRepository.findRenamedId(
    id: Long,
    songs: List<Song>,
    idOf: (Song) -> Long
): Long? {
    if (songs.isEmpty()) return null
    return getSongsByIdsOnce(songs.map { it.id })
        .mapTo(HashSet(), idOf)
        .singleOrNull()
        ?.takeIf { it != id }
}
