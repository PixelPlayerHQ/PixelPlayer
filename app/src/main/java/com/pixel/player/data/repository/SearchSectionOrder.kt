package com.pixel.player.data.repository

import com.pixel.player.data.database.NameMatch
import com.pixel.player.data.database.SearchQueryBuilder
import com.pixel.player.data.model.SearchFilterType
import com.pixel.player.data.model.SearchResultItem
import com.pixel.player.utils.foldText

/** After every [NameMatch]: a song or album that is only found by the name of its artist. */
private val FOUND_BY_ARTIST = NameMatch.entries.size
private val NO_RESULTS = FOUND_BY_ARTIST + 1

/**
 * The kinds of [sections], the one with the best match for [text] first, so that the name of an
 * artist brings up the artist and a title the song. With equal matches they stay in their order.
 * The songs and albums of a matching artist don't count as matches: there are always some. [text]
 * is folded and not empty.
 */
internal fun searchSectionOrder(
    text: String,
    sections: Map<SearchFilterType, List<SearchResultItem>>
): List<SearchFilterType> {
    val matcher = SearchQueryBuilder.NameMatcher(text)
    return sections
        .map { (type, items) -> type to (items.minOfOrNull { rankOf(it, matcher) } ?: NO_RESULTS) }
        .sortedBy { (_, rank) -> rank }
        .map { (type, _) -> type }
}

private fun rankOf(item: SearchResultItem, matcher: SearchQueryBuilder.NameMatcher): Int = when (item) {
    is SearchResultItem.SongItem ->
        rankOf(item.song.title, matcher) { listOf(item.song.artist) + item.song.artists.map { it.name } }
    is SearchResultItem.AlbumItem ->
        rankOf(item.album.title, matcher) { listOf(item.album.artist) }
    is SearchResultItem.ArtistItem -> rankOf(item.artist.name, matcher) { emptyList() }
    is SearchResultItem.PlaylistItem -> rankOf(item.playlist.name, matcher) { emptyList() }
}

private inline fun rankOf(
    name: String,
    matcher: SearchQueryBuilder.NameMatcher,
    artistNames: () -> List<String>
): Int {
    matcher.match(foldText(name))?.let { return it.ordinal }
    // Otherwise the words of the search are spread over the name and the artist: "bohemian queen".
    return if (artistNames().any { matcher.match(foldText(it)) != null }) FOUND_BY_ARTIST else NameMatch.ANYWHERE.ordinal
}
