package com.pixel.player.data.model

import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.youtube.YouTubeIds
import java.io.File
import java.util.EnumSet

/** Where a song comes from. What can be done with it follows from that: see [actionsIn]. */
enum class SongSource {
    /** An audio file the library indexes from the device. */
    LOCAL,

    /** A song on a Navidrome or Jellyfin server. */
    SERVER,

    /** A song of YouTube Music, in the library or not: see [isInLibrary]. */
    YOUTUBE,

    /** A live radio station. */
    RADIO,

    /** A file opened from another app that the library doesn't have. */
    EXTERNAL;

    companion object {
        /** Starts the id of an [EXTERNAL] song; the address it was opened from follows. */
        const val EXTERNAL_ID_PREFIX = "external:"

        fun of(song: Song): SongSource = when {
            RadioStationMedia.isStation(song.id) -> RADIO
            // Before servers, whose songs are downloaded in the same way.
            YouTubeIds.isSongUri(song.contentUriString) -> YOUTUBE
            CloudOfflineRepository.isCloudSong(song) -> SERVER
            (song.id.toLongOrNull() ?: 0L) > 0L -> LOCAL
            else -> EXTERNAL
        }

        /**
         * Whether a playlist can hold [songId]. Stations and files opened from other apps have no
         * library row to show in one. Server songs played without a library row keep their direct
         * ids: playlists on their server know them.
         */
        fun canBeStoredInPlaylist(songId: String): Boolean =
            !RadioStationMedia.isStation(songId) && !songId.startsWith(EXTERNAL_ID_PREFIX)
    }
}

/** Something a menu offers for a song. */
enum class SongAction {
    EDIT_TAGS,
    DELETE_FILE,
    SET_AS_TONE,

    /** Lyrics are saved next to the song file. For other songs the user picks where they go. */
    SAVE_LYRICS_NEXT_TO_FILE,

    /** The audio file; of a server song its download. */
    SHARE_FILE,

    /** The address of a station, or of a song on YouTube Music. */
    SHARE_LINK,
    DOWNLOAD,
    LIKE,
    ADD_TO_PLAYLIST,
    BOOKMARK,

    /** Start a radio from the song, or keep it out of mixes. With [START_RADIO] only the latter. */
    MIX,

    /** Start an endless station of YouTube Music from the song. */
    START_RADIO,

    /** Put a song of YouTube Music in the library, or take it out again. */
    SAVE_TO_LIBRARY,
    REMOVE_FROM_LIBRARY,
    FIND_ON_MUSICBRAINZ,
    OPEN_LIBRARY_PAGES,
    PIN_TO_HOME,

    /** Take the song out of the library while its file stays. */
    HIDE
}

private val LIBRARY_ACTIONS: Set<SongAction> = EnumSet.of(
    SongAction.LIKE,
    SongAction.ADD_TO_PLAYLIST,
    SongAction.BOOKMARK,
    SongAction.MIX,
    SongAction.FIND_ON_MUSICBRAINZ,
    SongAction.OPEN_LIBRARY_PAGES,
    SongAction.PIN_TO_HOME
)

/**
 * False for a song of YouTube Music that is only played or remembered. The library's songs carry
 * the time they were added, which those don't have.
 */
val Song.isInLibrary: Boolean
    get() = !YouTubeIds.isSongUri(contentUriString) || dateAdded > 0L

/**
 * What can be done with this song. Every song menu offers exactly these. [appStorage] is the app's
 * private folder: files in it are the app's own copies, not files of the user.
 *
 * [isSaved] only matters for a song of YouTube Music. This [Song] knows what was true when it was
 * read; a menu that stays open passes what `YouTubeLibrary.observeSavedIds` says now.
 */
fun Song.actionsIn(appStorage: File, isSaved: Boolean = isInLibrary): Set<SongAction> {
    val actions = EnumSet.noneOf(SongAction::class.java)
    when (SongSource.of(this)) {
        SongSource.LOCAL -> {
            actions += LIBRARY_ACTIONS
            actions += SongAction.HIDE
            // Sharing a CUE track shares its whole album image under the image's name, which is
            // deliberate. Other file actions target a file of the song's own, so a CUE track
            // must not offer them: editing, deleting or ringtoning would hit the whole image.
            actions += SongAction.SHARE_FILE
            if (!isCueTrack) {
                actions += SongAction.EDIT_TAGS
                actions += SongAction.DELETE_FILE
                actions += SongAction.SET_AS_TONE
                if (isUserFile(path, appStorage)) actions += SongAction.SAVE_LYRICS_NEXT_TO_FILE
            }
        }

        SongSource.SERVER -> {
            // One played straight from the server has no library row for these to refer to.
            if (id.toLongOrNull() != null) actions += LIBRARY_ACTIONS
            actions += SongAction.SHARE_FILE
            actions += SongAction.DOWNLOAD
        }

        SongSource.YOUTUBE -> {
            // None of these needs a library row: a like, a playlist and a download make one first.
            actions += SongAction.LIKE
            actions += SongAction.ADD_TO_PLAYLIST
            actions += SongAction.BOOKMARK
            actions += SongAction.DOWNLOAD
            actions += SongAction.START_RADIO
            actions += SongAction.SHARE_LINK
            if (isSaved) {
                actions += LIBRARY_ACTIONS
                actions += SongAction.REMOVE_FROM_LIBRARY
            } else {
                actions += SongAction.SAVE_TO_LIBRARY
            }
        }

        SongSource.RADIO -> {
            // Stations have their own favorites.
            actions += SongAction.LIKE
            actions += SongAction.SHARE_LINK
        }

        SongSource.EXTERNAL -> {
            actions += SongAction.SHARE_FILE
            if (isUserFile(path, appStorage)) {
                actions += SongAction.DELETE_FILE
                actions += SongAction.SET_AS_TONE
                actions += SongAction.SAVE_LYRICS_NEXT_TO_FILE
                if (mediaStoreAudioId() != null) actions += SongAction.EDIT_TAGS
            }
        }
    }
    return actions
}

/** The songs of this list whose tags can be edited, in their order. */
fun List<Song>.withEditableTags(appStorage: File): List<Song> =
    filter { SongAction.EDIT_TAGS in it.actionsIn(appStorage) }

/** The MediaStore id of this song's file, or null when MediaStore isn't where it came from. */
fun Song.mediaStoreAudioId(): Long? = when (SongSource.of(this)) {
    SongSource.LOCAL -> id.toLong()
    SongSource.SERVER, SongSource.YOUTUBE, SongSource.RADIO -> null
    SongSource.EXTERNAL ->
        mediaStoreAudioId(id.removePrefix(SongSource.EXTERNAL_ID_PREFIX)) ?: mediaStoreAudioId(contentUriString)
}

/**
 * The id in a `content://media/<volume>/audio/media/<id>` address. Ids of other providers, and of
 * the internal volume with the system's own sounds, name other things.
 */
fun mediaStoreAudioId(uriString: String): Long? {
    val address = uriString.substringBefore('?').substringBefore('#')
    if (!address.startsWith("content://media/", ignoreCase = true)) return null
    if (address.startsWith("content://media/internal/", ignoreCase = true)) return null
    if (!address.contains("/audio/media/", ignoreCase = true)) return null
    return address.substringAfterLast('/').toLongOrNull()?.takeIf { it > 0L }
}

/** Whether [path] is a file outside the app's own folder. */
internal fun isUserFile(path: String, appStorage: File): Boolean {
    val own = appStorage.path
    return path.startsWith('/') && !(path.startsWith(own) && path.getOrNull(own.length) == '/')
}
