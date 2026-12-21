package com.lostf1sh.pixelplayeross.data.radio

import androidx.annotation.StringRes
import com.lostf1sh.pixelplayeross.R
import java.util.Locale

/**
 * The Radio Browser tags shown as genre chips, each with a translatable label. Tags are free
 * text in any language, so the most used ones include places, station words and non-English
 * genre names; only these well-known genres become chips.
 */
object RadioGenres {

    private val labels: Map<String, Int> = mapOf(
        "pop" to R.string.radio_genre_pop,
        "rock" to R.string.radio_genre_rock,
        "news" to R.string.radio_genre_news,
        "talk" to R.string.radio_genre_talk,
        "jazz" to R.string.radio_genre_jazz,
        "classical" to R.string.radio_genre_classical,
        "dance" to R.string.radio_genre_dance,
        "hits" to R.string.radio_genre_hits,
        "top 40" to R.string.radio_genre_top_40,
        "oldies" to R.string.radio_genre_oldies,
        "60s" to R.string.radio_genre_60s,
        "70s" to R.string.radio_genre_70s,
        "80s" to R.string.radio_genre_80s,
        "90s" to R.string.radio_genre_90s,
        "00s" to R.string.radio_genre_00s,
        "country" to R.string.radio_genre_country,
        "christian" to R.string.radio_genre_christian,
        "gospel" to R.string.radio_genre_gospel,
        "electronic" to R.string.radio_genre_electronic,
        "house" to R.string.radio_genre_house,
        "techno" to R.string.radio_genre_techno,
        "trance" to R.string.radio_genre_trance,
        "edm" to R.string.radio_genre_edm,
        "hip hop" to R.string.radio_genre_hip_hop,
        "rap" to R.string.radio_genre_rap,
        "rnb" to R.string.radio_genre_rnb,
        "soul" to R.string.radio_genre_soul,
        "funk" to R.string.radio_genre_funk,
        "disco" to R.string.radio_genre_disco,
        "blues" to R.string.radio_genre_blues,
        "reggae" to R.string.radio_genre_reggae,
        "latin" to R.string.radio_genre_latin,
        "reggaeton" to R.string.radio_genre_reggaeton,
        "salsa" to R.string.radio_genre_salsa,
        "metal" to R.string.radio_genre_metal,
        "punk" to R.string.radio_genre_punk,
        "alternative" to R.string.radio_genre_alternative,
        "indie" to R.string.radio_genre_indie,
        "classic rock" to R.string.radio_genre_classic_rock,
        "folk" to R.string.radio_genre_folk,
        "world music" to R.string.radio_genre_world_music,
        "chillout" to R.string.radio_genre_chillout,
        "ambient" to R.string.radio_genre_ambient,
        "lounge" to R.string.radio_genre_lounge,
        "easy listening" to R.string.radio_genre_easy_listening,
        "smooth jazz" to R.string.radio_genre_smooth_jazz,
        "soundtrack" to R.string.radio_genre_soundtrack,
        "kpop" to R.string.radio_genre_kpop,
        "jpop" to R.string.radio_genre_jpop,
        "anime" to R.string.radio_genre_anime,
        "schlager" to R.string.radio_genre_schlager,
        "chanson" to R.string.radio_genre_chanson,
        "sports" to R.string.radio_genre_sports,
        "comedy" to R.string.radio_genre_comedy,
        "kids" to R.string.radio_genre_kids,
        "adult contemporary" to R.string.radio_genre_adult_contemporary,
        // Spellings of the same genre share its label.
        "hiphop" to R.string.radio_genre_hip_hop,
        "hip-hop" to R.string.radio_genre_hip_hop,
        "r&b" to R.string.radio_genre_rnb,
        "k-pop" to R.string.radio_genre_kpop,
        "j-pop" to R.string.radio_genre_jpop,
        "top40" to R.string.radio_genre_top_40,
        "soundtracks" to R.string.radio_genre_soundtrack,
    )

    fun isKnown(tag: String): Boolean = tag in labels

    @StringRes
    fun labelRes(tag: String): Int? = labels[tag]

    /**
     * Readable form of a free-text tag: `western-europe` becomes `Western Europe`. Used where
     * a tag has no curated label, such as a station's own tags.
     */
    fun displayName(tag: String, locale: Locale = Locale.getDefault()): String =
        tag.split('-', '_', ' ')
            .filter { it.isNotEmpty() }
            .joinToString(" ") { word -> word.replaceFirstChar { it.titlecase(locale) } }
}
