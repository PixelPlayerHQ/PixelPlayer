package com.pixel.player.presentation.settings.search

import com.pixel.player.R
import com.pixel.player.presentation.model.SettingsCategory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SettingsSearchIndexTest {

    private fun setting(
        id: String,
        title: String,
        subtitle: String = "",
        category: String = "",
        keywords: List<String> = emptyList()
    ) = SearchableSetting(
        spec = SettingSpec(
            id = id,
            titleStatic = title,
            category = SettingsCategory.PLAYBACK,
            subscreenRoute = "route",
            type = SettingType.ACTION
        ),
        title = title,
        subtitle = subtitle,
        category = category,
        keywords = keywords
    )

    private fun search(query: String, vararg settings: SearchableSetting) =
        SettingsSearchIndex(settings.asList()).search(query)

    private fun List<SearchResultSection>.ids() = flatMap { it.items }.map { it.spec.id }

    @Test
    fun `a match in the title comes before one in the keywords, the subtitle and the category`() {
        val sections = search(
            "sleep",
            setting("category", title = "One", category = "Sleep"),
            setting("subtitle", title = "Two", subtitle = "Stops when you sleep"),
            setting("keyword", title = "Three", keywords = listOf("sleep")),
            setting("prefix", title = "Sleep timer"),
            setting("exact", title = "Sleep")
        )

        assertEquals(listOf("exact", "prefix", "keyword", "subtitle", "category"), sections.ids())
        assertEquals(
            listOf(R.string.settings_search_section_top_matches, R.string.settings_search_section_related),
            sections.map { it.titleRes }
        )
        assertEquals(listOf("category"), sections.last().items.map { it.spec.id })
    }

    @Test
    fun `a misspelled word still finds its setting`() {
        assertEquals(
            listOf("equalizer"),
            search("equalzier", setting("equalizer", "Equalizer"), setting("theme", "Theme")).ids()
        )
    }
}
