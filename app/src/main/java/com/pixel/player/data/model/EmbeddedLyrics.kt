package com.pixel.player.data.model

import com.pixel.player.utils.EmbeddedLyricsIssueKind

/**
 * What to do when a song's embedded lyrics tag is present but cannot be used, and an online
 * lookup would be the next step. Asked once, then remembered.
 */
enum class EmbeddedLyricsFallbackPolicy {
    /** The user has not decided yet: the first occurrence prompts, nothing goes online meanwhile. */
    ASK,

    /** Silently fall back to online lyrics. */
    GO_ONLINE,

    /** Never look online automatically for these songs; leave them without lyrics. */
    KEEP_EMBEDDED;

    companion object {
        fun fromName(name: String?): EmbeddedLyricsFallbackPolicy =
            entries.find { it.name == name } ?: ASK
    }
}

/** An embedded lyrics tag that exists but cannot be used. Never carries title, artist or path. */
data class EmbeddedLyricsIssue(
    val songId: String,
    val kind: EmbeddedLyricsIssueKind,
    /** The tag key the content came from, e.g. `LYRICS` or `LYRICS:ENG`. */
    val tagKey: String,
    /** Best-effort label of the payload shape: `TTML`, `XML`, `JSON`, `Kugou`, `binary`. */
    val formatLabel: String,
    val fileExtension: String?
)

/** Outcome of resolving lyrics for a song under the user's source and fallback preferences. */
sealed interface LyricsResolution {
    data class Found(val lyrics: Lyrics) : LyricsResolution

    data object NotFound : LyricsResolution

    /**
     * The song has embedded lyrics that cannot be used and the user has not yet chosen whether
     * to go online. No network request was made.
     */
    data class EmbeddedUnusable(val issue: EmbeddedLyricsIssue) : LyricsResolution
}

/** What the sources ranked above an online search have for a song. Finding out never goes online. */
sealed interface OfflineLyrics {
    data class Found(val lyrics: Lyrics, val origin: Origin) : OfflineLyrics

    /** [unreadableTag] says why the song's own lyrics tag was skipped, when it has one. */
    data class Missing(val unreadableTag: EmbeddedLyricsIssueKind? = null) : OfflineLyrics

    enum class Origin {
        /** Picked, imported or edited by the user, or found online earlier. */
        SAVED,
        EMBEDDED,
        LOCAL_FILE
    }
}
