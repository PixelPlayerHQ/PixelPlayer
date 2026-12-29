package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.navidrome.NavidromeAccountsLoader
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.presentation.components.HomeMediaItem
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Finds what the library has right now for the pins on Home. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomePinResolver @Inject constructor(
    private val musicRepository: MusicRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val navidromeAccountsLoader: NavidromeAccountsLoader,
) {
    /**
     * The items behind [pins] in the same order, again whenever one of them changes. A pin whose
     * item is deleted, hidden or on a server that is off has none until the item is back.
     */
    fun observe(pins: List<HomePin>): Flow<ImmutableList<HomeMediaItem>> = combine(
        musicRepository.getSongsByIds(pins.filterIsInstance<HomePin.Song>().map { it.id }),
        musicRepository.getAlbumsByIds(pins.filterIsInstance<HomePin.Album>().map { it.id }),
        observePlaylists(pins.filterIsInstance<HomePin.Playlist>().map { it.id }),
    ) { songs, albums, playlists ->
        val songsById = songs.associateBy { it.id }
        val albumsById = albums.associateBy { it.id }
        pins.mapNotNull { pin ->
            when (pin) {
                is HomePin.Song -> songsById[pin.id]?.let { HomeMediaItem.SongEntry(it) }
                is HomePin.Album -> albumsById[pin.id]?.let { album ->
                    HomeMediaItem.AlbumEntry(
                        albumId = album.id,
                        title = album.title,
                        subtitle = album.albumArtist?.takeIf { it.isNotBlank() } ?: album.artist,
                        artworkModel = album.albumArtUriString,
                    )
                }
                is HomePin.Playlist -> playlists[pin.id]
            }
        }.toImmutableList()
    }.distinctUntilChanged()

    /** The playlists among [playlistIds] that exist and whose server is on, by id. */
    private fun observePlaylists(playlistIds: List<String>): Flow<Map<String, HomeMediaItem.PlaylistEntry>> {
        if (playlistIds.isEmpty()) return flowOf(emptyMap())
        val pinnedIds = playlistIds.toHashSet()
        return combine(
            playlistPreferencesRepository.playlistRowsFlow,
            navidromeAccountsLoader.observeSwitchedOffPlaylists(),
        ) { rows, isSwitchedOff ->
            rows.filter { it.id in pinnedIds && !isSwitchedOff(it.id) }
        }
            .distinctUntilChanged()
            .flatMapLatest { rows ->
                observeFirstSongArtwork(rows.filter { it.coverImageUri == null }.map { it.id })
                    .map { artwork ->
                        rows.associate { row ->
                            row.id to HomeMediaItem.PlaylistEntry(
                                playlistId = row.id,
                                title = row.name,
                                subtitle = null,
                                artworkModel = row.coverImageUri ?: artwork[row.id],
                            )
                        }
                    }
            }
    }

    /** The cover of the first song the library has of each of [playlistIds], by playlist id. */
    private fun observeFirstSongArtwork(playlistIds: List<String>): Flow<Map<String, String?>> {
        if (playlistIds.isEmpty()) return flowOf(emptyMap())
        return playlistPreferencesRepository.playlistPreviewsFlow
            .map { previews -> playlistIds.associateWith { previews[it]?.coverSongIds?.firstOrNull() } }
            .distinctUntilChanged()
            .flatMapLatest { firstSongIds ->
                musicRepository.getSongsByIds(firstSongIds.values.filterNotNull().distinct()).map { songs ->
                    val artworkBySongId = songs.associate { it.id to it.albumArtUriString }
                    firstSongIds.mapValues { (_, songId) -> artworkBySongId[songId] }
                }
            }
    }
}
