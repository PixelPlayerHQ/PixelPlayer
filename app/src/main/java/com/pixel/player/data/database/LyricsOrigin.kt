package com.pixel.player.data.database

/** Values of [LyricsEntity.source]: where a song's saved lyrics came from. */
object LyricsOrigin {
    /** Imported from a file or edited by the user. */
    const val MANUAL = "manual"

    /** Found on LRCLIB and chosen by the user. */
    const val PICKED = "picked"

    /** Found on LRCLIB by the automatic lookup. */
    const val REMOTE = "remote"

    /** Read from a lyrics file next to the song. */
    const val LOCAL_FILE = "local_file"

    /** Read from the media server of a streamed song. */
    const val SERVER = "server"

    /**
     * Whether lyrics with this [source] are the user's own choice, which no automatic source may
     * replace. Backups can restore lyrics without a known source, so those count as chosen.
     */
    fun isUserChoice(source: String?): Boolean =
        source != REMOTE && source != LOCAL_FILE && source != SERVER
}
