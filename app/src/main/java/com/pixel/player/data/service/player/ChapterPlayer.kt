package com.pixel.player.data.service.player

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.pixel.player.data.chapters.ChapterController
import com.pixel.player.data.chapters.SongChapters
import com.pixel.player.data.preferences.PreviousButtonBehavior

/**
 * Lets the session move through the chapters of a song and show which one plays.
 *
 * [seekToNext] and [seekToPrevious] go from chapter to chapter, and past the ends to the next or
 * previous song as [innerPlayer] does. The notification, lock screen, headset and Bluetooth keys,
 * Android Auto and the home-screen widget all use these two. The calls for a whole media item
 * always change the song.
 *
 * The name of the chapter is the display title of the metadata, which the lock screen and the
 * notification show. Title and artist stay those of the song, for scrobblers and Bluetooth.
 *
 * @param untitledName the name shown for a chapter without one, by its index.
 */
@OptIn(UnstableApi::class)
class ChapterPlayer(
    val innerPlayer: Player,
    private val chapterController: ChapterController,
    private val previousBehaviorProvider: () -> PreviousButtonBehavior,
    private val untitledName: (index: Int) -> String,
) : ForwardingPlayer(innerPlayer) {

    private val listeners = LinkedHashSet<Player.Listener>()

    /** What the listeners were last told. */
    private var shownName: String? = null
    private var offeredNext = false

    /**
     * The inner player reports its metadata and commands as they are without chapters. This follows
     * them up; it runs once all listeners have those events.
     */
    private val innerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (shownName != null && events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) reportMetadata()
            if (offeredNext && events.contains(Player.EVENT_AVAILABLE_COMMANDS_CHANGED)) reportCommands()
        }
    }

    override fun addListener(listener: Player.Listener) {
        if (listeners.isEmpty()) super.addListener(innerListener)
        listeners.add(listener)
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(listener)
        // The inner player outlives this wrapper.
        if (listeners.remove(listener) && listeners.isEmpty()) super.removeListener(innerListener)
    }

    /** Tells the listeners what another chapter, or a song with or without them, changes. */
    fun onChaptersChanged() {
        val chapters = currentChapters()
        val name = chapters?.currentName()
        val offersNext = chapters?.hasNext == true
        val isNameNew = name != shownName
        val isOfferNew = offersNext != offeredNext
        shownName = name
        offeredNext = offersNext
        if (isNameNew) reportMetadata()
        if (isOfferNew) reportCommands()
    }

    private fun reportMetadata() {
        val metadata = mediaMetadata
        listeners.toList().forEach { it.onMediaMetadataChanged(metadata) }
    }

    private fun reportCommands() {
        val commands = availableCommands
        listeners.toList().forEach { it.onAvailableCommandsChanged(commands) }
    }

    private fun currentChapters(): SongChapters? =
        if (chapterController.chapters.value == null) null else chapterController.chaptersOf(currentMediaItem?.mediaId)

    private fun SongChapters.currentName(): String? =
        current?.let { chapter -> chapter.title.ifEmpty { untitledName(currentIndex) } }

    override fun getMediaMetadata(): MediaMetadata {
        val metadata = super.getMediaMetadata()
        val name = currentChapters()?.currentName() ?: return metadata
        return metadata.buildUpon().setDisplayTitle(name).build()
    }

    // The last song of the queue has no next one, but may have another chapter.
    override fun isCommandAvailable(command: Int): Boolean =
        super.isCommandAvailable(command) || (command == COMMAND_SEEK_TO_NEXT && currentChapters()?.hasNext == true)

    override fun getAvailableCommands(): Player.Commands {
        val commands = super.getAvailableCommands()
        if (currentChapters()?.hasNext != true) return commands
        return commands.buildUpon().add(COMMAND_SEEK_TO_NEXT).build()
    }

    override fun seekToNext() {
        val startMs = currentChapters()?.nextStartMs(currentPosition)
        if (startMs != null) seekTo(startMs) else super.seekToNext()
    }

    override fun seekToPrevious() {
        val startMs = currentChapters()?.previousStartMs(currentPosition) { playedMs ->
            previousBehaviorProvider() == PreviousButtonBehavior.RESTART_TRACK && playedMs > maxSeekToPreviousPosition
        }
        if (startMs != null) seekTo(startMs) else super.seekToPrevious()
    }
}
