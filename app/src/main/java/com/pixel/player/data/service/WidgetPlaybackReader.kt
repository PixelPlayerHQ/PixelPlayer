package com.pixel.player.data.service

import android.content.Context
import android.os.Build
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.pixel.player.R
import com.pixel.player.data.model.PlayerInfo
import com.pixel.player.data.model.QueueItem
import com.pixel.player.data.preferences.ThemePreference
import com.pixel.player.data.preferences.ThemePreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.utils.MediaItemBuilder
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Reads from the player what [PlayerWidgetUpdater] shows. */
internal class WidgetPlaybackReader(
    /** Carries the app's language. */
    private val context: Context,
    private val musicRepository: MusicRepository,
    private val themePreferencesRepository: ThemePreferencesRepository,
) {
    /** Call on the player's thread; [isPlaying] is what the play button shows. */
    fun read(player: Player, isPlaying: Boolean, isShuffleOn: Boolean, isFavorite: Boolean): WidgetPlayback {
        val currentItem = player.currentMediaItem
        val timeline = player.currentTimeline
        val nextIndex = player.nextMediaItemIndex
        val repeatMode = player.repeatMode
        val isShuffledByPlayer = player.shuffleModeEnabled
        return WidgetPlayback(isEmpty = currentItem == null) {
            val metadata = currentItem?.mediaMetadata
            WidgetSong(
                info = PlayerInfo(
                    mediaId = currentItem?.mediaId.orEmpty(),
                    songTitle = context.resources.titleLabel(metadata?.title?.toString().orEmpty()),
                    artistName = context.resources.artistLabel(metadata?.artist?.toString().orEmpty()),
                    isPlaying = isPlaying,
                    isFavorite = isFavorite,
                    queue = nextSongs(timeline, nextIndex, repeatMode, isShuffledByPlayer),
                    isShuffleEnabled = isShuffleOn,
                    repeatMode = repeatMode,
                ),
                artwork = currentItem?.let {
                    WidgetArtworkRequest(
                        mediaId = it.mediaId,
                        uris = it.mediaMetadata.artworkUris(),
                        embedded = it.mediaMetadata.artworkData,
                        palette = palette()
                    )
                }
            )
        }
    }

    /** Null for the system's colors: the launcher then picks them, and follows a new wallpaper. */
    private suspend fun palette(): WidgetPalette? {
        val usesSystemColors = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            themePreferencesRepository.playerThemePreferenceFlow.first() == ThemePreference.DYNAMIC
        if (usesSystemColors) return null
        return WidgetPalette(
            style = themePreferencesRepository.albumArtPaletteStyleFlow.first(),
            colorAccuracy = themePreferencesRepository.albumArtColorAccuracyFlow.first()
        )
    }

    /** Follows the player's own order, so that shuffle and repeat all previews match. */
    private suspend fun nextSongs(
        timeline: Timeline,
        nextIndex: Int,
        repeatMode: Int,
        isShuffledByPlayer: Boolean,
    ): List<QueueItem> {
        if (timeline.isEmpty) return emptyList()
        // Next leaves a song that repeats, as Player.getNextMediaItemIndex does.
        val navigationMode = if (repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else repeatMode
        val indices = widgetQueuePreviewIndices(firstIndex = nextIndex, limit = QUEUE_PREVIEW_LIMIT) { index ->
            if (index in 0 until timeline.windowCount) {
                timeline.getNextWindowIndex(index, navigationMode, isShuffledByPlayer)
            } else {
                C.INDEX_UNSET
            }
        }
        val window = Timeline.Window()
        return indices
            .filter { it in 0 until timeline.windowCount }
            .mapNotNull { nextSong(timeline.getWindow(it, window).mediaItem) }
    }

    private suspend fun nextSong(mediaItem: MediaItem): QueueItem? {
        val metadata = mediaItem.mediaMetadata
        val uri = metadata.artworkUris().firstOrNull()
        val isProviderArtwork = uri?.startsWith("content://${context.packageName}.provider") == true
        val needsLibrary = metadata.title.isNullOrBlank() || metadata.artist.isNullOrBlank() ||
            uri == null || isProviderArtwork
        val song = if (needsLibrary) librarySong(mediaItem.mediaId) else null
        val artworkUri = if (uri == null || isProviderArtwork) {
            song?.let(::widgetArtworkUri)?.toString() ?: uri
        } else {
            uri
        }
        return mediaItem.toWidgetQueueItem(
            fallbackTitle = song?.title.orEmpty().ifBlank { context.getString(R.string.unknown_song_title) },
            fallbackArtist = song?.displayArtist.orEmpty(),
            fallbackArtworkUri = artworkUri,
        )?.let {
            it.copy(
                title = context.resources.titleLabel(it.title),
                artist = context.resources.artistLabel(it.artist)
            )
        }
    }

    private suspend fun librarySong(mediaId: String) = try {
        withContext(Dispatchers.IO) { musicRepository.getSong(mediaId).first() }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun MediaMetadata.artworkUris(): List<String> =
        listOf(extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_ALBUM_ART), artworkUri?.toString())
            .mapNotNull { widgetArtworkUri(it)?.toString() }
            .distinct()

    private companion object {
        const val QUEUE_PREVIEW_LIMIT = 4
    }
}
