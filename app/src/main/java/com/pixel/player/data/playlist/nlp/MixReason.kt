package com.pixel.player.data.playlist.nlp

import androidx.compose.runtime.Immutable
import com.pixel.player.data.model.Song
import kotlinx.serialization.Serializable

/**
 * Why a generated mix (Smart Mix, a Daily Mix made with it, Keep playing) picked a song, as
 * shown by "Why this song?". Each is a short fact the ranker actually used.
 */
@Immutable
@Serializable
sealed interface MixReason {
    /** The request named this artist. */
    @Serializable
    data class RequestedArtist(val artist: String) : MixReason

    /** The request asked for music like [artist]; this song shares its genres. */
    @Serializable
    data class SimilarArtist(val artist: String) : MixReason

    @Serializable
    data class MatchedGenre(val genre: String) : MixReason

    /** Released in the requested years. */
    @Serializable
    data class Era(val year: Int) : MixReason

    /** The song's genre fits the requested mood. */
    @Serializable
    data class Mood(val mood: MoodProfile) : MixReason

    @Serializable
    data class Tempo(val bpm: Int) : MixReason

    /** The title or album has words of the request. */
    @Serializable
    data object MatchedWords : MixReason

    @Serializable
    data object Liked : MixReason

    @Serializable
    data class PlayedOften(val plays: Int) : MixReason

    @Serializable
    data object NotPlayedYet : MixReason

    @Serializable
    data object RecentlyAdded : MixReason

    /** Daily Mix: one of the artists the user plays most. */
    @Serializable
    data class FrequentArtist(val artist: String) : MixReason

    /** Daily Mix: one of the genres the user plays most. */
    @Serializable
    data class FrequentGenre(val genre: String) : MixReason

    /** Keep playing: by the same artist as [seedTitle] in the queue. */
    @Serializable
    data class SameArtistAs(val seedTitle: String) : MixReason

    /** Keep playing: the same genre as [seedTitle] in the queue. */
    @Serializable
    data class SameGenreAs(val seedTitle: String, val genre: String) : MixReason

    /** Keep playing: from around the same years as [seedTitle] in the queue. */
    @Serializable
    data class SameEraAs(val seedTitle: String, val year: Int) : MixReason

    /** Keep playing: the Navidrome/Subsonic server lists it as similar to [seedTitle]. */
    @Serializable
    data class ServerSimilar(val seedTitle: String) : MixReason

    /** No single strong signal: it rounds out the mix. */
    @Serializable
    data object RoundsOut : MixReason
}

/** Builds [MixReason]s from what the rankers already know. Pure. */
object MixReasons {
    const val MAX_REASONS = 3
    private const val OFTEN_PLAYED = 10
    private const val ERA_YEARS = 3
    private const val TEMPO_TOLERANCE_BPM = 12f
    private const val TOP_ARTISTS = 10
    private const val TOP_GENRES = 5

    /**
     * Why [indexed] fits the Smart Mix request [parsed]. [similarArtistName] is the display
     * name of [PlaylistIntentEngine.ParsedQuery.similarToArtist].
     */
    fun forSmartMix(
        indexed: IndexedSong,
        parsed: PlaylistIntentEngine.ParsedQuery,
        playCount: Int,
        bpm: Float?,
        similarArtistName: String?,
    ): List<MixReason> {
        val song = indexed.song
        val reasons = ArrayList<MixReason>(MAX_REASONS)
        // The requested artist may be a guest on someone else's song.
        indexed.creditedAs(parsed.requiredArtists)?.let { reasons += MixReason.RequestedArtist(it) }
        if (similarArtistName != null && indexed.genreStems.any { it in parsed.similarSeedGenreStems }) {
            reasons += MixReason.SimilarArtist(similarArtistName)
        }
        val genreMatched = (parsed.matchedGenreStems.isNotEmpty() && indexed.genreStems.any { it in parsed.matchedGenreStems }) ||
            parsed.requiredGenres.any { GenreTaxonomy.matchesGenre(indexed.evidenceGenre, it) } ||
            parsed.requiredGenreTags.any { GenreTaxonomy.containsTag(indexed.evidenceGenre, it) } ||
            (parsed.queryGenreFamilies.isNotEmpty() && indexed.genreFamily in parsed.queryGenreFamilies)
        if (genreMatched) displayGenre(indexed)?.let { reasons += MixReason.MatchedGenre(it) }
        if (parsed.yearRanges.any { song.year in it }) reasons += MixReason.Era(song.year)
        parsed.moods.firstOrNull { it.kind == MoodKind.GENRE && it in indexed.genreMoods }?.let { reasons += MixReason.Mood(it) }
        val targetBpm = parsed.effectiveTargetBpm
        if (targetBpm != null && bpm != null && kotlin.math.abs(bpm - targetBpm) <= TEMPO_TOLERANCE_BPM) {
            reasons += MixReason.Tempo(bpm.toInt())
        }
        if (reasons.isEmpty() && parsed.contentStems.any { it in indexed.titleStems || it in indexed.albumStems }) {
            reasons += MixReason.MatchedWords
        }
        if (playCount == 0 && (MoodProfile.DISCOVERY in parsed.moods || MoodProfile.UNPLAYED in parsed.moods)) {
            reasons += MixReason.NotPlayedYet
        }
        // Every song of such a mix is there for its date or its plays, however old or few they are.
        if (MoodProfile.RECENT in parsed.moods) reasons += MixReason.RecentlyAdded
        if (MoodProfile.MOST_PLAYED in parsed.moods && playCount > 0) reasons += MixReason.PlayedOften(playCount)
        addHabits(reasons, song, playCount)
        return finish(reasons)
    }

    /** Why Keep playing picked [song] after [seeds] (the end of the queue, last song last). */
    fun forContinuation(song: Song, seeds: List<Song>, playCount: Int): List<MixReason> {
        val reasons = ArrayList<MixReason>(MAX_REASONS)
        val artist = key(song.primaryArtist.name)
        val genre = song.genre?.let(::key).orEmpty()
        // The latest seed that explains the pick; closer to the end of the queue reads better.
        for (seed in seeds.asReversed()) {
            if (artist.isNotEmpty() && artist == key(seed.primaryArtist.name)) {
                reasons += MixReason.SameArtistAs(seed.title)
                break
            }
        }
        if (genre.isNotEmpty()) {
            seeds.asReversed().firstOrNull { it.genre?.let(::key) == genre }?.let {
                reasons += MixReason.SameGenreAs(it.title, song.genre!!.trim())
            }
        }
        if (song.year > 0 && reasons.size < 2) {
            seeds.asReversed().firstOrNull { it.year > 0 && kotlin.math.abs(it.year - song.year) <= ERA_YEARS }?.let {
                reasons += MixReason.SameEraAs(it.title, song.year)
            }
        }
        addHabits(reasons, song, playCount)
        return finish(reasons)
    }

    /**
     * Why the Daily Mix, which ranks by listening habits, holds [song]: liked, one of the most
     * played artists or genres of [library], played often, or not played yet.
     */
    fun forListeningHabits(
        song: Song,
        library: List<Song>,
        playCounts: Map<String, Int>,
        favoriteIds: Set<String>,
    ): List<MixReason> {
        val reasons = ArrayList<MixReason>(MAX_REASONS)
        if (song.id in favoriteIds) reasons += MixReason.Liked
        val artistPlays = HashMap<String, Int>()
        val genrePlays = HashMap<String, Int>()
        for (other in library) {
            val plays = playCounts[other.id] ?: continue
            if (plays <= 0) continue
            key(other.primaryArtist.name).takeIf { it.isNotEmpty() }?.let { artistPlays.merge(it, plays, Int::plus) }
            other.genre?.let(::key)?.takeIf { it.isNotEmpty() }?.let { genrePlays.merge(it, plays, Int::plus) }
        }
        val artist = key(song.primaryArtist.name)
        if (artist.isNotEmpty() && artist in topKeys(artistPlays, TOP_ARTISTS)) {
            reasons += MixReason.FrequentArtist(song.primaryArtist.name)
        }
        val genre = song.genre?.let(::key).orEmpty()
        if (genre.isNotEmpty() && genre in topKeys(genrePlays, TOP_GENRES)) {
            reasons += MixReason.FrequentGenre(song.genre!!.trim())
        }
        val plays = playCounts[song.id] ?: 0
        if (plays >= OFTEN_PLAYED) reasons += MixReason.PlayedOften(plays)
        if (plays == 0) reasons += MixReason.NotPlayedYet
        return finish(reasons)
    }

    private fun topKeys(weights: Map<String, Int>, count: Int): Set<String> =
        weights.entries.sortedByDescending { it.value }.take(count).mapTo(HashSet()) { it.key }

    /** Why the server's similar-songs list put [song] after [seed]. */
    fun forServerPick(song: Song, seed: Song, playCount: Int): List<MixReason> {
        val reasons = arrayListOf<MixReason>(MixReason.ServerSimilar(seed.title))
        addHabits(reasons, song, playCount)
        return finish(reasons)
    }

    private fun addHabits(reasons: MutableList<MixReason>, song: Song, playCount: Int) {
        if (song.isFavorite) reasons += MixReason.Liked
        if (playCount >= OFTEN_PLAYED) reasons += MixReason.PlayedOften(playCount)
    }

    private fun finish(reasons: List<MixReason>): List<MixReason> =
        reasons.distinct().take(MAX_REASONS).ifEmpty { listOf(MixReason.RoundsOut) }

    private fun displayGenre(indexed: IndexedSong): String? =
        indexed.song.genre?.trim()?.takeIf { indexed.hasRecognizedGenre && it.isNotEmpty() }
            ?: indexed.evidenceGenre.takeIf { it.isNotBlank() }?.replaceFirstChar { it.titlecase() }

    private fun key(value: String): String = NlpText.normalize(value).trim()
}
