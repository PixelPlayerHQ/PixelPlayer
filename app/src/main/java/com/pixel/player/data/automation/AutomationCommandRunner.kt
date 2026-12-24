package com.pixel.player.data.automation

import androidx.media3.common.Player
import androidx.media3.common.util.Util
import com.pixel.player.data.model.Song
import com.pixel.player.data.playlist.NlpPlaylistGenerator
import com.pixel.player.data.playlist.PlaylistContents
import com.pixel.player.data.playlist.nlp.SmartMixRequest
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.service.auto.AutoMediaBrowseTree
import com.pixel.player.data.service.auto.AutoVoiceRequest
import com.pixel.player.data.playlist.importer.PlaylistTextNormalizer
import kotlinx.coroutines.flow.first
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** What [AutomationCommandRunner] needs from the playback service. */
interface AutomationPlaybackHost {
    val player: Player

    /** Plays the queue in the player, or the saved one; false when there is none. */
    suspend fun playCurrentOrSavedQueue(): Boolean

    /** Replaces the queue with [songs] and plays from the first, or mixed when asked to [shuffle]. */
    suspend fun playSongs(songs: List<Song>, playlistId: String?, shuffle: Boolean)

    /** Stops playback after [minutes]; while nothing plays, they count from when it starts. */
    fun setSleepTimer(minutes: Int)

    suspend fun cancelSleepTimer()
}

/**
 * Runs [AutomationCommand]s in the playback service, only while "Allow automation apps" is on:
 * the service is exported for media browsers, so a command can reach it without the receiver.
 */
@Singleton
class AutomationCommandRunner @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val playlistContents: PlaylistContents,
    private val musicRepository: MusicRepository,
    private val autoMediaBrowseTree: AutoMediaBrowseTree,
    private val nlpPlaylistGenerator: NlpPlaylistGenerator,
) {
    suspend fun run(command: AutomationCommand, host: AutomationPlaybackHost) {
        if (!userPreferencesRepository.allowAutomationAppsFlow.first()) {
            Timber.tag(TAG).i("Ignored %s: automation apps are not allowed", command.action)
            return
        }
        val player = host.player
        when (command) {
            AutomationCommand.Play -> play(host)
            AutomationCommand.Pause -> player.pause()
            AutomationCommand.TogglePlayback -> if (Util.shouldShowPlayButton(player)) play(host) else player.pause()
            AutomationCommand.Next -> if (player.mediaItemCount > 0) player.seekToNext()
            AutomationCommand.Previous -> if (player.mediaItemCount > 0) player.seekToPrevious()
            AutomationCommand.ShuffleAll -> {
                val songs = musicRepository.getRandomSongs(SHUFFLE_ALL_LIMIT)
                playOrLog(host, command, songs, playlistId = null, shuffle = true)
            }
            is AutomationCommand.PlayPlaylist -> {
                val contents = command.id?.let { playlistContents.songsOf(it) }
                    ?: command.name?.let { name ->
                        PlaylistTextNormalizer
                            .bestNameMatch(playlistPreferencesRepository.getPlaylistRowsOnce(), name) { it.name }
                            ?.let { playlistContents.songsOf(it.id) }
                    }
                playOrLog(host, command, contents?.songs.orEmpty(), contents?.playlist?.id, command.shuffle)
            }
            is AutomationCommand.PlayAlbum -> {
                val queue = autoMediaBrowseTree.namedQueue(
                    AutoVoiceRequest(
                        query = command.album,
                        focus = AutoVoiceRequest.Focus.ALBUM,
                        album = command.album,
                        artist = command.artist,
                    ),
                )
                playOrLog(host, command, queue?.songs.orEmpty(), playlistId = null, command.shuffle)
            }
            is AutomationCommand.PlayArtist -> {
                val queue = autoMediaBrowseTree.namedQueue(
                    AutoVoiceRequest(query = command.artist, focus = AutoVoiceRequest.Focus.ARTIST, artist = command.artist),
                )
                playOrLog(host, command, queue?.songs.orEmpty(), playlistId = null, command.shuffle)
            }
            is AutomationCommand.SmartMix -> {
                // The command's own length wins over one written in the prompt.
                val prompt = SmartMixRequest.prompt(command.prompt, selectedLength = command.length)
                val songs = nlpPlaylistGenerator.generate(prompt, command.length, command.length).songs
                playOrLog(host, command, songs, playlistId = null, shuffle = false)
            }
            is AutomationCommand.SleepTimer ->
                if (command.minutes == 0) host.cancelSleepTimer() else host.setSleepTimer(command.minutes)
        }
    }

    private suspend fun play(host: AutomationPlaybackHost) {
        if (host.playCurrentOrSavedQueue()) return
        // Nothing to resume (a fresh install): start the library instead of doing nothing.
        val songs = musicRepository.getRandomSongs(SHUFFLE_ALL_LIMIT)
        playOrLog(host, AutomationCommand.Play, songs, playlistId = null, shuffle = true)
    }

    private suspend fun playOrLog(
        host: AutomationPlaybackHost,
        command: AutomationCommand,
        songs: List<Song>,
        playlistId: String?,
        shuffle: Boolean,
    ) {
        if (songs.isEmpty()) {
            // What already plays keeps playing rather than stopping for a name that matched nothing.
            Timber.tag(TAG).i("%s matched nothing to play", command.action)
            return
        }
        Timber.tag(TAG).d("%s plays %d songs", command.action, songs.size)
        host.playSongs(songs, playlistId, shuffle)
    }

    private companion object {
        const val TAG = "Automation"
        const val SHUFFLE_ALL_LIMIT = 500
    }
}
