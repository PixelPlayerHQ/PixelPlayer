package com.pixel.player.data.automation

import androidx.media3.common.Player
import com.pixel.player.data.model.Song
import com.pixel.player.data.playlist.NlpPlaylistGenerator
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.service.auto.AutoMediaBrowseTree
import com.pixel.player.data.service.auto.AutoVoiceRequest
import com.pixel.player.data.shuffle.RuleBasedShuffle
import com.pixel.player.data.shuffle.ShuffleRules
import com.pixel.player.data.shuffle.ShuffleRulesSource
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

    /** Replaces the queue with [songs] and plays from the first. */
    suspend fun playSongs(songs: List<Song>, playlistId: String?)

    fun setSleepTimer(minutes: Int)

    fun cancelSleepTimer()
}

/**
 * Runs [AutomationCommand]s in the playback service, only while "Allow automation apps" is on:
 * the service is exported for media browsers, so a command can reach it without the receiver.
 */
@Singleton
class AutomationCommandRunner @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val musicRepository: MusicRepository,
    private val autoMediaBrowseTree: AutoMediaBrowseTree,
    private val nlpPlaylistGenerator: NlpPlaylistGenerator,
    private val shuffleRulesSource: ShuffleRulesSource,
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
            AutomationCommand.TogglePlayback -> if (player.isPlaying || player.playWhenReady) player.pause() else play(host)
            AutomationCommand.Next -> if (player.mediaItemCount > 0) player.seekToNext()
            AutomationCommand.Previous -> if (player.mediaItemCount > 0) player.seekToPrevious()
            AutomationCommand.ShuffleAll -> {
                val songs = musicRepository.getRandomSongs(SHUFFLE_ALL_LIMIT)
                playOrLog(host, command, shuffled(songs, shuffleRulesSource.load()), playlistId = null)
            }
            is AutomationCommand.PlayPlaylist -> {
                val playlist = command.id?.let { playlistPreferencesRepository.getPlaylistOnce(it) }
                    ?: command.name?.let { name ->
                        PlaylistTextNormalizer
                            .bestNameMatch(playlistPreferencesRepository.getPlaylistRowsOnce(), name) { it.name }
                            ?.let { playlistPreferencesRepository.getPlaylistOnce(it.id) }
                    }
                val songs = playlist?.let { found ->
                    val byId = musicRepository.getSongsByIdsOnce(found.songIds).associateBy { it.id }
                    found.songIds.mapNotNull(byId::get)
                }.orEmpty()
                playOrLog(host, command, maybeShuffled(songs, command.shuffle), playlist?.id)
            }
            is AutomationCommand.PlayAlbum -> {
                val queue = autoMediaBrowseTree.voiceQueue(
                    AutoVoiceRequest(
                        query = command.album,
                        focus = AutoVoiceRequest.Focus.ALBUM,
                        album = command.album,
                        artist = command.artist,
                    ),
                )
                playOrLog(host, command, maybeShuffled(queue?.songs.orEmpty(), command.shuffle), playlistId = null)
            }
            is AutomationCommand.PlayArtist -> {
                val queue = autoMediaBrowseTree.voiceQueue(
                    AutoVoiceRequest(query = command.artist, focus = AutoVoiceRequest.Focus.ARTIST, artist = command.artist),
                )
                playOrLog(host, command, maybeShuffled(queue?.songs.orEmpty(), command.shuffle), playlistId = null)
            }
            is AutomationCommand.SmartMix -> {
                val songs = nlpPlaylistGenerator.generate(command.prompt, command.length, command.length).songs
                playOrLog(host, command, songs, playlistId = null)
            }
            is AutomationCommand.SleepTimer ->
                if (command.minutes == 0) host.cancelSleepTimer() else host.setSleepTimer(command.minutes)
        }
    }

    private suspend fun play(host: AutomationPlaybackHost) {
        if (host.playCurrentOrSavedQueue()) return
        // Nothing to resume (a fresh install): start the library instead of doing nothing.
        val songs = musicRepository.getRandomSongs(SHUFFLE_ALL_LIMIT)
        playOrLog(host, AutomationCommand.Play, shuffled(songs, shuffleRulesSource.load()), playlistId = null)
    }

    private suspend fun playOrLog(
        host: AutomationPlaybackHost,
        command: AutomationCommand,
        songs: List<Song>,
        playlistId: String?,
    ) {
        if (songs.isEmpty()) {
            // What already plays keeps playing rather than stopping for a name that matched nothing.
            Timber.tag(TAG).i("%s matched nothing to play", command.action)
            return
        }
        Timber.tag(TAG).d("%s plays %d songs", command.action, songs.size)
        host.playSongs(songs, playlistId)
    }

    private suspend fun maybeShuffled(songs: List<Song>, shuffle: Boolean): List<Song> =
        if (shuffle) shuffled(songs, shuffleRulesSource.load()) else songs

    private fun shuffled(songs: List<Song>, rules: ShuffleRules): List<Song> =
        if (rules.isActive) RuleBasedShuffle.songs(songs, rules) else songs.shuffled()

    private companion object {
        const val TAG = "Automation"
        const val SHUFFLE_ALL_LIMIT = 500
    }
}
