package com.lostf1sh.pixelplayeross.data.network.navidrome

import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAlbum
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeArtist
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeSong

/** `getAlbumList2` list types. [BY_YEAR] needs `fromYear`/`toYear`, [BY_GENRE] needs `genre`. */
enum class SubsonicAlbumListType(val value: String) {
    RANDOM("random"),
    NEWEST("newest"),
    HIGHEST("highest"),
    FREQUENT("frequent"),
    RECENT("recent"),
    ALPHABETICAL_BY_NAME("alphabeticalByName"),
    ALPHABETICAL_BY_ARTIST("alphabeticalByArtist"),
    STARRED("starred"),
    BY_YEAR("byYear"),
    BY_GENRE("byGenre")
}

/**
 * The `search3` query value meaning "everything", which differs between servers:
 * gonic only accepts the literal `""`, Nextcloud Music documents an empty value,
 * Navidrome accepts both.
 */
enum class SubsonicSearchAllQuery(val value: String) {
    QUOTED("\"\""),
    EMPTY("")
}

/**
 * `getScanStatus`. [count], [folderCount], [lastScan] and [scanType] are Navidrome/OpenSubsonic
 * additions and are null on servers that don't report them.
 *
 * @property lastScan Last scan time in epoch milliseconds.
 */
data class SubsonicScanStatus(
    val scanning: Boolean,
    val count: Long? = null,
    val folderCount: Long? = null,
    val lastScan: Long? = null,
    val scanType: String? = null
)

/**
 * `getArtists` / `getIndexes`.
 *
 * @property lastModified Library change time in epoch milliseconds (Navidrome: last scan start).
 *   `getIndexes(ifModifiedSince)` returns no artists when nothing changed since then.
 */
data class SubsonicArtistIndex(
    val lastModified: Long? = null,
    val ignoredArticles: String? = null,
    val artists: List<NavidromeArtist> = emptyList()
)

/** `getStarred2`. Each item carries its `starred` time. */
data class SubsonicStarred(
    val artists: List<NavidromeArtist> = emptyList(),
    val albums: List<NavidromeAlbum> = emptyList(),
    val songs: List<NavidromeSong> = emptyList()
)

/**
 * `getPlayQueue` / `getPlayQueueByIndex`.
 *
 * @property currentId Current song id (`getPlayQueue`).
 * @property currentIndex Current 0-based index (`getPlayQueueByIndex`).
 * @property positionMs Position within the current song.
 * @property changed Last save time in epoch milliseconds, 0 when the queue was never saved.
 */
data class SubsonicPlayQueue(
    val songs: List<NavidromeSong>,
    val currentId: String? = null,
    val currentIndex: Int? = null,
    val positionMs: Long = 0L,
    val changed: Long = 0L,
    val changedBy: String? = null,
    val username: String? = null
)

/**
 * One `structuredLyrics` entry from `getLyricsBySongId`.
 *
 * Timestamps are raw server values; apply [offsetMs] with [displayTimeMs].
 *
 * @property lang Language as sent; `xxx` and `und` mean unknown (see [isLanguageKnown]).
 * @property kind `main`, `translation` or `pronunciation` (songLyrics v2 with `enhanced=true`);
 *   null means `main`.
 * @property offsetMs Positive means lyrics appear sooner.
 * @property cueLines Word/syllable timing (songLyrics v2, synced entries only).
 */
data class SubsonicStructuredLyrics(
    val lang: String?,
    val synced: Boolean,
    val lines: List<SubsonicLyricLine>,
    val offsetMs: Long = 0L,
    val kind: String? = null,
    val displayArtist: String? = null,
    val displayTitle: String? = null,
    val agents: List<SubsonicLyricAgent> = emptyList(),
    val cueLines: List<SubsonicLyricCueLine> = emptyList()
) {
    val isMain: Boolean
        get() = kind == null || kind == KIND_MAIN

    val isLanguageKnown: Boolean
        get() = !lang.isNullOrBlank() && lang != "xxx" && lang != "und"

    /** The entry's lines as plain text, one per line. */
    val text: String
        get() = lines.joinToString("\n") { it.value }

    /** When a raw server timestamp should be shown, after applying [offsetMs]. */
    fun displayTimeMs(rawMs: Long): Long = rawMs - offsetMs

    companion object {
        const val KIND_MAIN = "main"
        const val KIND_TRANSLATION = "translation"
        const val KIND_PRONUNCIATION = "pronunciation"
    }
}

/** A lyric line. [startMs] is null for unsynced lyrics; [endMs] only when the source has an exact end (v2). */
data class SubsonicLyricLine(
    val value: String,
    val startMs: Long? = null,
    val endMs: Long? = null
)

/** songLyrics v2 `cueLine`: word/syllable timing for the line at [index]. */
data class SubsonicLyricCueLine(
    val index: Int,
    val value: String,
    val startMs: Long? = null,
    val endMs: Long? = null,
    val agentId: String? = null,
    val cues: List<SubsonicLyricCue> = emptyList()
)

/** One timed word/syllable. [byteStart]/[byteEnd] index into the UTF-8 bytes of the cue line's value. */
data class SubsonicLyricCue(
    val value: String,
    val startMs: Long,
    val endMs: Long? = null,
    val byteStart: Int? = null,
    val byteEnd: Int? = null
)

/** songLyrics v2 vocal agent (`role`: main, voice, bg, group). */
data class SubsonicLyricAgent(
    val id: String,
    val role: String? = null,
    val name: String? = null
)

/**
 * The entry to show by default: a `main` layer, synced before unsynced, ignoring empty entries.
 */
fun List<SubsonicStructuredLyrics>.preferredLyrics(): SubsonicStructuredLyrics? {
    val main = filter { it.isMain && it.lines.isNotEmpty() }
    return main.firstOrNull { it.synced } ?: main.firstOrNull()
}
