package com.pixel.player.presentation.share

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel
import kotlin.random.Random

/** Cards are laid out on a canvas this many dp wide, then exported at [ShareCardAspect.widthPx]. */
internal const val CARD_DESIGN_WIDTH_DP = 360f

/** Accent families a card can pick from the artwork palette: primary, secondary, tertiary. */
internal const val SHARE_CARD_ACCENT_VARIANTS = 3

enum class ShareCardTheme(@StringRes val labelRes: Int) {
    ARTWORK(R.string.share_card_theme_artwork),
    MINIMAL(R.string.share_card_theme_minimal),
    POSTER(R.string.share_card_theme_poster),
    POLAROID(R.string.share_card_theme_polaroid),
    BLOCK(R.string.share_card_theme_block),
    RECEIPT(R.string.share_card_theme_receipt),
}

enum class ShareCardAspect(val widthPx: Int, val heightPx: Int, @StringRes val labelRes: Int) {
    STORY(1080, 1920, R.string.share_card_aspect_story),
    PORTRAIT(1080, 1350, R.string.share_card_aspect_portrait),
    SQUARE(1080, 1080, R.string.share_card_aspect_square);

    val ratio: Float get() = widthPx.toFloat() / heightPx

    /** Height of the design canvas, in the card's own dp. */
    val designHeightDp: Float get() = CARD_DESIGN_WIDTH_DP * heightPx / widthPx

    /** How many entries per ranked list a listening card has room for. */
    val listeningEntries: Int
        get() = when (this) {
            STORY -> 5
            PORTRAIT -> 4
            SQUARE -> 3
        }
}

/** Light or dark card, chosen independently of the app theme. */
enum class ShareCardTone { LIGHT, DARK }

@Immutable
data class ShareCardOptions(
    val theme: ShareCardTheme,
    val tone: ShareCardTone,
    val aspect: ShareCardAspect = ShareCardAspect.STORY,
    val accentVariant: Int = 0,
    val showCover: Boolean = true,
    val showTitleArtist: Boolean = true,
) {
    fun withNextTheme(): ShareCardOptions {
        val themes = ShareCardTheme.entries
        return copy(theme = themes[(theme.ordinal + 1) % themes.size])
    }

    /**
     * A different look with the same layout choices: theme, tone and accent are shuffled, aspect
     * and the cover/title switches stay as the user set them. Never returns the same look.
     */
    fun randomized(random: Random): ShareCardOptions {
        val themes = ShareCardTheme.entries
        val tones = ShareCardTone.entries
        while (true) {
            val candidate = copy(
                theme = themes[random.nextInt(themes.size)],
                tone = tones[random.nextInt(tones.size)],
                accentVariant = random.nextInt(SHARE_CARD_ACCENT_VARIANTS),
            )
            if (candidate != this) return candidate
        }
    }

    companion object {
        fun defaultFor(content: ShareCardContent, darkTone: Boolean): ShareCardOptions = ShareCardOptions(
            theme = when (content) {
                is ShareCardContent.Listening -> ShareCardTheme.RECEIPT
                is ShareCardContent.Lyrics, is ShareCardContent.NowPlaying -> ShareCardTheme.ARTWORK
            },
            tone = if (darkTone) ShareCardTone.DARK else ShareCardTone.LIGHT,
        )
    }
}

/** The song a card is about; for a listening card, the top song (its cover tints the card). */
@Immutable
data class ShareCardSubject(
    val title: String,
    val artist: String,
    val album: String,
    val artworkUri: String?,
    val durationMs: Long = 0L,
)

internal fun Song.toShareCardSubject(resources: Resources): ShareCardSubject = ShareCardSubject(
    title = resources.titleLabel(title),
    artist = resources.artistLabel(displayArtist),
    album = resources.albumLabel(album),
    artworkUri = albumArtUriString,
    durationMs = duration,
)

/** One ranked row of a listening card: a song (with its artist) or an artist. */
@Immutable
data class ShareCardRankedEntry(
    val title: String,
    val subtitle: String?,
    val value: String,
)

@Immutable
sealed interface ShareCardContent {
    val subject: ShareCardSubject

    /** Name of the cached PNG; each kind overwrites its previous image. */
    val fileStem: String

    /** Whether the "Title & artist" switch means anything for this content. */
    val hasOptionalTitle: Boolean get() = false

    @Immutable
    data class Lyrics(override val subject: ShareCardSubject, val lines: List<String>) : ShareCardContent {
        override val fileStem: String get() = "lyrics_card"
        override val hasOptionalTitle: Boolean get() = true
    }

    @Immutable
    data class NowPlaying(
        override val subject: ShareCardSubject,
        /** Only the playing song is labeled "Now playing"; any other song gets a neutral label. */
        val isCurrentSong: Boolean,
    ) : ShareCardContent {
        override val fileStem: String get() = "song_card"

        @get:StringRes
        val headlineRes: Int
            get() = if (isCurrentSong) R.string.share_card_now_playing else R.string.share_card_song_pick
    }

    @Immutable
    data class Listening(
        override val subject: ShareCardSubject,
        val rangeLabel: String,
        val periodEndMillis: Long,
        val totalTime: String,
        val playCount: Int,
        val uniqueSongs: Int,
        val topSongs: List<ShareCardRankedEntry>,
        val topArtists: List<ShareCardRankedEntry>,
    ) : ShareCardContent {
        override val fileStem: String get() = "listening_card"
    }
}
