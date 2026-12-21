package com.lostf1sh.pixelplayeross.data.jellyfin.model

/**
 * Lyrics of one item from Jellyfin's `/Audio/{itemId}/Lyrics` (10.9+), with times in milliseconds.
 *
 * @property offsetMs The LRC `[offset:]` the server read; positive means lyrics appear sooner.
 * @property isSynced The server's own flag, null when it sent no metadata.
 */
data class JellyfinLyrics(
    val lines: List<JellyfinLyricLine>,
    val offsetMs: Long = 0L,
    val isSynced: Boolean? = null
)

/** A lyric line; [startMs] is null for unsynced lyrics, [cues] empty without word timing (10.11+). */
data class JellyfinLyricLine(
    val text: String,
    val startMs: Long? = null,
    val cues: List<JellyfinLyricCue> = emptyList()
)

/** A timed part of [JellyfinLyricLine.text], from char index [position] up to [endPosition]. */
data class JellyfinLyricCue(
    val position: Int,
    val endPosition: Int,
    val startMs: Long,
    val endMs: Long? = null
)
