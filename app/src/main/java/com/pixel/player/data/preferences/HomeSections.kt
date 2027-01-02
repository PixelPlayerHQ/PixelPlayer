package com.pixel.player.data.preferences

import androidx.compose.runtime.Immutable
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet

/** The sections of Home, declared in their default order. */
enum class HomeSection(val storageKey: String) {
    /** The header with the shuffle button together with the collage. */
    YOUR_MIX("your_mix"),

    /** Stations of YouTube Music. Empty while that is off. */
    STATIONS("stations"),
    RECAP("recap"),
    CONTINUE_LISTENING("continue_listening"),
    PINNED("pinned"),
    DAILY_MIX("daily_mix"),
    JUMP_BACK_IN("jump_back_in"),
    SMART_MIX("smart_mix"),
    RECENTLY_PLAYED("recently_played"),
    RECENTLY_ADDED("recently_added"),
    LISTENING_STATS("listening_stats");

    companion object {
        fun fromStorageKey(key: String): HomeSection? = entries.firstOrNull { it.storageKey == key }
    }
}

/** The user's Home: [order] holds every section once, the [hidden] ones included. */
@Immutable
data class HomeSections(
    val order: ImmutableList<HomeSection> = DEFAULT_ORDER,
    val hidden: ImmutableSet<HomeSection> = persistentSetOf()
) {
    fun shows(section: HomeSection): Boolean = section !in hidden

    fun withVisibility(section: HomeSection, visible: Boolean): HomeSections =
        copy(hidden = (if (visible) hidden - section else hidden + section).toImmutableSet())

    /** Takes over the order of [keys]; sections missing there go to their default place. */
    fun withOrder(keys: List<String>): HomeSections =
        copy(order = complete(keys.mapNotNull(HomeSection::fromStorageKey).distinct()))

    /**
     * The visible sections from top to bottom.
     *
     * In the [wide] arrangement Daily Mix and the listening stats share one row, so
     * [HomeSection.DAILY_MIX] stands for both and the stats are left out. The row takes the place
     * of whichever of the two comes first. If one of them is hidden, the other fills its own row.
     *
     * Wide windows have a default order of their own, with Recently played above that row. It
     * holds until the user moves a section; from then on wide windows follow the user's order too.
     * Hiding a section never moves the others.
     */
    fun arranged(wide: Boolean): ImmutableList<HomeSection> {
        val sections = (if (wide && order == DEFAULT_ORDER) WIDE_DEFAULT_ORDER else order).filter(::shows)
        if (!wide || !shows(HomeSection.DAILY_MIX) || !shows(HomeSection.LISTENING_STATS)) {
            return sections.toImmutableList()
        }
        return sections
            .map { if (it == HomeSection.LISTENING_STATS) HomeSection.DAILY_MIX else it }
            .distinct()
            .toImmutableList()
    }

    /** The storage keys in order, separated by commas, with a mark before the hidden ones. */
    fun encode(): String = order.joinToString(SEPARATOR) { section ->
        if (shows(section)) section.storageKey else HIDDEN_MARK + section.storageKey
    }

    companion object {
        private const val SEPARATOR = ","
        private const val HIDDEN_MARK = "!"

        val DEFAULT_ORDER: ImmutableList<HomeSection> = HomeSection.entries.toImmutableList()

        private val WIDE_DEFAULT_ORDER: ImmutableList<HomeSection> = persistentListOf(
            HomeSection.YOUR_MIX,
            HomeSection.STATIONS,
            HomeSection.RECAP,
            HomeSection.CONTINUE_LISTENING,
            HomeSection.PINNED,
            HomeSection.RECENTLY_PLAYED,
            HomeSection.DAILY_MIX,
            HomeSection.LISTENING_STATS,
            HomeSection.JUMP_BACK_IN,
            HomeSection.SMART_MIX,
            HomeSection.RECENTLY_ADDED
        )

        val DEFAULT = HomeSections()

        /**
         * Reads what [encode] wrote, also in another version of the app: unknown entries are
         * dropped, and sections that did not exist yet show up at their default place.
         */
        fun decode(stored: String?): HomeSections {
            if (stored == null) return DEFAULT
            val listed = LinkedHashSet<HomeSection>()
            val hidden = mutableSetOf<HomeSection>()
            stored.split(SEPARATOR).forEach { entry ->
                val section = HomeSection.fromStorageKey(entry.removePrefix(HIDDEN_MARK)) ?: return@forEach
                if (listed.add(section) && entry.startsWith(HIDDEN_MARK)) hidden += section
            }
            return HomeSections(order = complete(listed), hidden = hidden.toImmutableSet())
        }

        /** Adds each section missing in [listed] behind the one it follows by default. */
        private fun complete(listed: Collection<HomeSection>): ImmutableList<HomeSection> {
            val order = listed.toMutableList()
            DEFAULT_ORDER.forEachIndexed { index, section ->
                if (section !in order) {
                    // Goes through the default order, so the section before is already in the list.
                    order.add(if (index == 0) 0 else order.indexOf(DEFAULT_ORDER[index - 1]) + 1, section)
                }
            }
            return order.toImmutableList()
        }
    }
}
