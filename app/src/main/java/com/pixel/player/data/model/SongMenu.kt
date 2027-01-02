package com.pixel.player.data.model

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/** What the song menu puts together while the user has not moved anything out of place. */
enum class SongMenuSection { HEADER, QUEUE, LISTEN, FILE }

/**
 * The actions of the song menu the user can hide and move, declared in their default order. Those
 * with an [action] are only offered for songs that have it.
 */
enum class SongMenuItem(
    val storageKey: String,
    val section: SongMenuSection,
    val action: SongAction? = null
) {
    LIKE("like", SongMenuSection.HEADER, SongAction.LIKE),
    SHARE("share", SongMenuSection.HEADER),
    PLAY_NEXT("play_next", SongMenuSection.QUEUE),
    ADD_TO_QUEUE("add_to_queue", SongMenuSection.QUEUE),
    PLAY_LAST("play_last", SongMenuSection.QUEUE),

    /** Takes the song out of the library again once it is in there. */
    SAVE_TO_LIBRARY("save_to_library", SongMenuSection.LISTEN),
    ADD_TO_PLAYLIST("add_to_playlist", SongMenuSection.LISTEN, SongAction.ADD_TO_PLAYLIST),
    PIN_TO_HOME("pin_to_home", SongMenuSection.LISTEN, SongAction.PIN_TO_HOME),
    START_RADIO("start_radio", SongMenuSection.LISTEN, SongAction.MIX),
    EXCLUDE_FROM_MIX("exclude_from_mix", SongMenuSection.LISTEN, SongAction.MIX),
    DOWNLOAD("download", SongMenuSection.LISTEN, SongAction.DOWNLOAD),
    SHARE_CARD("share_card", SongMenuSection.FILE),
    OPEN_SOURCE("open_source", SongMenuSection.FILE),
    SET_AS_TONE("set_as_tone", SongMenuSection.FILE, SongAction.SET_AS_TONE),
    FIND_ON_MUSICBRAINZ("find_on_musicbrainz", SongMenuSection.FILE, SongAction.FIND_ON_MUSICBRAINZ),
    CLEAN_UP_TAGS("clean_up_tags", SongMenuSection.FILE),
    HIDE_FROM_LIBRARY("hide_from_library", SongMenuSection.FILE, SongAction.HIDE);

    companion object {
        fun fromStorageKey(key: String): SongMenuItem? = entries.firstOrNull { it.storageKey == key }
    }
}

/** Whether a song with these [actions] has something to do for this entry. */
fun SongMenuItem.isOfferedFor(actions: Set<SongAction>): Boolean = when (this) {
    SongMenuItem.SHARE -> SongAction.SHARE_FILE in actions || SongAction.SHARE_LINK in actions
    SongMenuItem.START_RADIO -> SongAction.MIX in actions || SongAction.START_RADIO in actions
    SongMenuItem.SAVE_TO_LIBRARY -> SongAction.SAVE_TO_LIBRARY in actions || SongAction.REMOVE_FROM_LIBRARY in actions
    else -> action == null || action in actions
}

/** The user's song menu: the [visible] actions from top to bottom. The others are hidden. */
@Immutable
data class SongMenu(val visible: ImmutableList<SongMenuItem>) {

    /** The storage keys of the visible actions in order, then the hidden ones with a mark. */
    fun encode(): String = (
        visible.map { it.storageKey } +
            SongMenuItem.entries.filter { it !in visible }.map { HIDDEN_MARK + it.storageKey }
        ).joinToString(SEPARATOR)

    companion object {
        private const val SEPARATOR = ","
        private const val HIDDEN_MARK = "!"

        val DEFAULT = SongMenu(SongMenuItem.entries.toImmutableList())

        /** A menu that shows the actions of [keys], in their order. */
        fun of(keys: List<String>): SongMenu =
            SongMenu(keys.mapNotNull(SongMenuItem::fromStorageKey).distinct().toImmutableList())

        /**
         * Reads what [encode] wrote, also in another version of the app: unknown actions are
         * dropped, and those that did not exist yet show up behind the one they follow by default.
         */
        fun decode(stored: String?): SongMenu {
            if (stored == null) return DEFAULT
            val keys = stored.split(SEPARATOR)
            val visible = of(keys).visible.toMutableList()
            val known = keys.mapNotNullTo(HashSet()) { SongMenuItem.fromStorageKey(it.removePrefix(HIDDEN_MARK)) }
            SongMenuItem.entries.forEachIndexed { index, item ->
                if (item !in known) {
                    val previous = SongMenuItem.entries.subList(0, index).lastOrNull { it in visible }
                    visible.add(if (previous == null) 0 else visible.indexOf(previous) + 1, item)
                }
            }
            return SongMenu(visible.toImmutableList())
        }
    }
}

/** How a part of the song menu is drawn. */
enum class SongMenuBlockStyle {
    /** Buttons beside the play button. */
    HEADER,

    /** Connected buttons in one row. */
    QUEUE,

    /** One row for each action. */
    ROWS
}

@Immutable
data class SongMenuBlock(val style: SongMenuBlockStyle, val items: ImmutableList<SongMenuItem>)

/**
 * [items] as the song menu draws them, in their order. The first block is always the header with
 * the play button, which takes header actions only from the start of the menu; further down they
 * are rows. Rows keep the gaps between their sections until the user mixes the sections.
 */
fun songMenuBlocks(items: List<SongMenuItem>): List<SongMenuBlock> {
    val header = items.takeWhile { it.section == SongMenuSection.HEADER }
    val rest = items.drop(header.size)
    val rowSections = rest.map { it.section }.filter { it != SongMenuSection.QUEUE }
    val keepsSections = rowSections == rowSections.sorted()

    val groups = mutableListOf<MutableList<SongMenuItem>>()
    for (item in rest) {
        val previous = groups.lastOrNull()?.last()
        val isNewGroup = previous == null || when {
            item.section == previous.section -> false
            item.section == SongMenuSection.QUEUE || previous.section == SongMenuSection.QUEUE -> true
            else -> keepsSections
        }
        if (isNewGroup) groups += mutableListOf(item) else groups.last() += item
    }
    return listOf(SongMenuBlock(SongMenuBlockStyle.HEADER, header.toImmutableList())) + groups.map { group ->
        val style = if (group.first().section == SongMenuSection.QUEUE) SongMenuBlockStyle.QUEUE else SongMenuBlockStyle.ROWS
        SongMenuBlock(style, group.toImmutableList())
    }
}
