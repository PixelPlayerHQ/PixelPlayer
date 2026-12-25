package com.pixel.player.data.musicbrainz

import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.worker.creditedArtists
import com.pixel.player.utils.isMissingName
import com.pixel.player.utils.untaggedTitleWithoutGuests
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class MusicBrainzRepository @Inject constructor(
    private val api: MusicBrainzApiService,
    private val musicDao: MusicDao,
    private val userPreferencesRepository: UserPreferencesRepository
) {
    suspend fun search(song: Song): List<MusicBrainzMatch> = withContext(Dispatchers.IO) {
        // Guests named by the title are credited next to a missing artist, as in "<unknown>, Dido".
        val hasArtist = !isMissingName(song.artist)
        api.searchRecording(
            title = if (hasArtist) song.title else untaggedTitleWithoutGuests(song.title),
            artist = song.displayArtist.takeIf { hasArtist },
            album = song.album.takeUnless(::isMissingName),
            durationMs = song.duration.takeIf { it > 0L }
        )
    }

    suspend fun apply(song: Song, match: MusicBrainzMatch) = withContext(Dispatchers.IO) {
        val songId = song.id.toLongOrNull()
            ?: musicDao.getSongIdByContentUri(song.contentUriString)
            ?: error("Song is not present in the unified library")
        musicDao.applyMusicBrainzMatchAndArtistLinks(
            songId = songId,
            title = match.title,
            artist = match.artist,
            artistRefs = userPreferencesRepository.creditedArtists(match.artist, song.title),
            album = match.album,
            year = match.year,
            recordingId = match.recordingId,
            releaseId = match.releaseId,
            artistId = match.artistId
        )
    }
}
