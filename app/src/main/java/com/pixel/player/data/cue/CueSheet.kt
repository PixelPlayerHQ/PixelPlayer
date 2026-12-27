package com.pixel.player.data.cue

/** A parsed CUE sheet: one album image split into tracks. */
data class CueSheet(
    val title: String?,
    val performer: String?,
    val year: Int?,
    val genre: String?,
    val discNumber: Int?,
    val files: List<CueFile>,
)

/** One audio file of a CUE sheet, usually the album image. */
data class CueFile(
    /** The name or relative path as written after `FILE`, without quotes. */
    val fileName: String,
    val tracks: List<CueTrack>,
)

/** One track of a [CueFile], as a window of the audio file in milliseconds. */
data class CueTrack(
    val number: Int,
    val title: String?,
    val performer: String?,
    /** `INDEX 01`: where the track itself begins. */
    val startMs: Long,
    /**
     * Where the track ends: the next track's `INDEX 00` pregap when it has one, otherwise its
     * `INDEX 01`. Null for the last track of the file; the caller fills in the file duration.
     */
    val endMs: Long?,
)
