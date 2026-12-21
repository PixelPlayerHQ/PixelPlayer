package com.lostf1sh.pixelplayeross.presentation.recap

import androidx.compose.runtime.Immutable
import com.lostf1sh.pixelplayeross.data.preferences.RecapChapter
import com.lostf1sh.pixelplayeross.data.stats.ListeningPersonality
import com.lostf1sh.pixelplayeross.data.stats.ListeningRecap
import com.lostf1sh.pixelplayeross.data.stats.RecapPeriod
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository.SongPlaybackSummary
import com.lostf1sh.pixelplayeross.data.stats.peakIndex
import com.lostf1sh.pixelplayeross.presentation.viewmodel.ColorSchemePair
import com.lostf1sh.pixelplayeross.utils.GenreParser
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/** How many entries the ranked slides show, the leader included. */
internal const val RECAP_RANKING_SIZE = 5

@Immutable
sealed interface RecapUiState {
    data object Loading : RecapUiState

    /** The period has too little listening (or none) for a story. */
    data class NotEnoughData(val period: RecapPeriod) : RecapUiState

    data class Ready(val model: RecapUiModel) : RecapUiState
}

@Immutable
data class RecapUiModel(
    val period: RecapPeriod,
    val isSoFar: Boolean,
    val slides: ImmutableList<RecapSlide>,
    /** Whether slides may move on by themselves (the recap setting; motion and a11y can still stop it). */
    val autoAdvance: Boolean = true,
    /** Colours from the top song's artwork, when that colour source is chosen and available. */
    val artworkScheme: ColorSchemePair? = null
)

@Immutable
data class RecapArtistItem(
    val name: String,
    val durationMs: Long,
    val songCount: Int,
    /** The artist's picture, else the cover of their most played track. */
    val imageUri: String?
)

@Immutable
data class RecapAlbumItem(
    val title: String,
    val artUri: String?,
    val durationMs: Long,
    val playCount: Int
)

@Immutable
data class RecapSongItem(
    val songId: String,
    val title: String,
    /** Null when the song has no artist tag. */
    val artist: String?,
    val artUri: String?,
    val durationMs: Long,
    val playCount: Int
)

@Immutable
data class RecapGenreItem(
    val name: String,
    val durationMs: Long,
    /** Share of all listening, from 0 to 1. */
    val share: Float
)

/** One page of the recap story. Each chapter appears at most once, so [key] is stable. */
@Immutable
sealed interface RecapSlide {
    val chapter: RecapChapter
    val key: String get() = chapter.name

    data class Intro(val period: RecapPeriod, val isSoFar: Boolean) : RecapSlide {
        override val chapter: RecapChapter get() = RecapChapter.INTRO
    }

    data class Minutes(
        val period: RecapPeriod,
        val totalMs: Long,
        val activeDays: Int,
        val averageDailyMs: Long
    ) : RecapSlide {
        override val chapter: RecapChapter get() = RecapChapter.MINUTES
    }

    data class Months(
        /** Twelve entries, January first. */
        val monthlyMs: ImmutableList<Long>,
        val peakMonthIndex: Int
    ) : RecapSlide {
        override val chapter: RecapChapter get() = RecapChapter.MONTHS
    }

    data class Clock(
        /** Twenty-four entries, midnight first. */
        val hourlyMs: ImmutableList<Long>,
        val personality: ListeningPersonality,
        val favoriteDay: DayOfWeek?
    ) : RecapSlide {
        override val chapter: RecapChapter get() = RecapChapter.CLOCK
    }

    data class Dedication(
        val period: RecapPeriod,
        val longestStreakDays: Int,
        val longestSessionMs: Long,
        val biggestDay: LocalDate,
        val biggestDayMs: Long,
        val firstSong: RecapSongItem?
    ) : RecapSlide {
        override val chapter: RecapChapter get() = RecapChapter.DEDICATION
    }

    data class Genres(val genres: ImmutableList<RecapGenreItem>) : RecapSlide {
        override val chapter: RecapChapter get() = RecapChapter.GENRES
    }

    data class Decade(val decade: Int, val share: Float) : RecapSlide {
        override val chapter: RecapChapter get() = RecapChapter.DECADE
    }

    data class TopAlbums(
        val albums: ImmutableList<RecapAlbumItem>,
        val uniqueAlbums: Int
    ) : RecapSlide {
        override val chapter: RecapChapter get() = RecapChapter.TOP_ALBUMS
    }

    data class TopArtists(
        val artists: ImmutableList<RecapArtistItem>,
        val uniqueArtists: Int
    ) : RecapSlide {
        override val chapter: RecapChapter get() = RecapChapter.TOP_ARTISTS
    }

    data class TopSongs(
        val songs: ImmutableList<RecapSongItem>,
        val uniqueSongs: Int
    ) : RecapSlide {
        override val chapter: RecapChapter get() = RecapChapter.TOP_SONGS
    }

    data class Summary(
        val period: RecapPeriod,
        val isSoFar: Boolean,
        val totalMs: Long,
        val topArtist: RecapArtistItem?,
        val topSong: RecapSongItem?,
        val topGenre: String?,
        val topAlbum: RecapAlbumItem?,
        val personality: ListeningPersonality,
        /** Whether the period's recap mix has any song still in the library to play or save. */
        val hasMix: Boolean
    ) : RecapSlide {
        override val chapter: RecapChapter get() = RecapChapter.SUMMARY
    }
}

/**
 * The story for [recap]: intro, minutes and summary always, every other slide only when it has
 * something to show and is not in [hiddenChapters]. The repository's "unknown" buckets are
 * grouping keys, never shown, and neither are the cloud source placeholders
 * ([GenreParser.isSourcePlaceholder]) among genres.
 *
 * @param artistImages picture per artist name, see [RecapArtistItem.imageUri].
 * @param hasMix whether the recap mix has any song still in the library.
 * @param hiddenChapters chapters the user switched off; [RecapChapter.alwaysOn] ones still show.
 */
internal fun buildRecapSlides(
    recap: ListeningRecap,
    isSoFar: Boolean,
    artistImages: Map<String, String>,
    hasMix: Boolean,
    hiddenChapters: Set<RecapChapter> = emptySet()
): List<RecapSlide> {
    val summary = recap.summary
    val totalMs = summary.totalDurationMs

    val artists = summary.topArtists
        .filter { it.artist != PlaybackStatsRepository.UNKNOWN_ARTIST && it.totalDurationMs > 0L }
        .take(RECAP_RANKING_SIZE)
        .map {
            RecapArtistItem(
                name = it.artist,
                durationMs = it.totalDurationMs,
                songCount = it.uniqueSongs,
                imageUri = artistImages[it.artist]
            )
        }
    val albums = summary.topAlbums
        .filter { it.album != PlaybackStatsRepository.UNKNOWN_ALBUM && it.totalDurationMs > 0L }
        .take(RECAP_RANKING_SIZE)
        .map {
            RecapAlbumItem(
                title = it.album,
                artUri = it.albumArtUri,
                durationMs = it.totalDurationMs,
                playCount = it.playCount
            )
        }
    // Jellyfin and Navidrome songs without a genre are stored under the source's name.
    val genres = summary.topGenres
        .filter {
            it.genre != PlaybackStatsRepository.UNKNOWN_GENRE &&
                !GenreParser.isSourcePlaceholder(it.genre) &&
                it.totalDurationMs > 0L
        }
        .take(RECAP_RANKING_SIZE)
        .map {
            RecapGenreItem(
                name = it.genre,
                durationMs = it.totalDurationMs,
                share = if (totalMs > 0L) (it.totalDurationMs.toFloat() / totalMs).coerceIn(0f, 1f) else 0f
            )
        }
    val songs = summary.topSongs
        .filter { it.totalDurationMs > 0L }
        .take(RECAP_RANKING_SIZE)
        .map { it.toRecapItem() }

    return buildList {
        add(RecapSlide.Intro(period = recap.period, isSoFar = isSoFar))
        add(
            RecapSlide.Minutes(
                period = recap.period,
                totalMs = totalMs,
                activeDays = summary.activeDays,
                // The Stats year view's own per-day figure, so the two screens agree.
                averageDailyMs = summary.averageDailyDurationMs
            )
        )
        peakIndex(recap.monthlyDurationsMs)?.let { peak ->
            add(RecapSlide.Months(monthlyMs = recap.monthlyDurationsMs.toImmutableList(), peakMonthIndex = peak))
        }
        if (recap.hourlyDurationsMs.any { it > 0L }) {
            add(
                RecapSlide.Clock(
                    hourlyMs = recap.hourlyDurationsMs.toImmutableList(),
                    personality = recap.personality,
                    favoriteDay = recap.favoriteDayOfWeek
                )
            )
        }
        recap.biggestDay?.let { biggestDay ->
            add(
                RecapSlide.Dedication(
                    period = recap.period,
                    longestStreakDays = summary.longestStreakDays,
                    longestSessionMs = summary.longestSessionDurationMs,
                    biggestDay = biggestDay,
                    biggestDayMs = recap.biggestDayDurationMs,
                    firstSong = recap.firstSong?.let { first ->
                        RecapSongItem(
                            songId = first.songId,
                            title = first.title,
                            artist = first.artist.displayableArtist(),
                            artUri = first.albumArtUri,
                            durationMs = 0L,
                            playCount = 0
                        )
                    }
                )
            )
        }
        if (genres.isNotEmpty()) add(RecapSlide.Genres(genres.toImmutableList()))
        recap.topDecade?.let { decade -> add(RecapSlide.Decade(decade = decade, share = recap.topDecadeShare)) }
        if (albums.isNotEmpty()) {
            add(RecapSlide.TopAlbums(albums = albums.toImmutableList(), uniqueAlbums = recap.uniqueAlbums))
        }
        if (artists.isNotEmpty()) {
            add(RecapSlide.TopArtists(artists = artists.toImmutableList(), uniqueArtists = recap.uniqueArtists))
        }
        if (songs.isNotEmpty()) {
            add(RecapSlide.TopSongs(songs = songs.toImmutableList(), uniqueSongs = summary.uniqueSongs))
        }
        add(
            RecapSlide.Summary(
                period = recap.period,
                isSoFar = isSoFar,
                totalMs = totalMs,
                topArtist = artists.firstOrNull(),
                topSong = songs.firstOrNull(),
                topGenre = genres.firstOrNull()?.name,
                topAlbum = albums.firstOrNull(),
                personality = recap.personality,
                hasMix = hasMix
            )
        )
    }.filter { it.chapter.alwaysOn || it.chapter !in hiddenChapters }
}

private fun SongPlaybackSummary.toRecapItem() = RecapSongItem(
    songId = songId,
    title = title,
    artist = artist.displayableArtist(),
    artUri = albumArtUri,
    durationMs = totalDurationMs,
    playCount = playCount
)

/** Null for a blank tag or the repository's own fallback name. */
private fun String.displayableArtist(): String? =
    takeIf { it.isNotBlank() && it != PlaybackStatsRepository.UNKNOWN_ARTIST }
