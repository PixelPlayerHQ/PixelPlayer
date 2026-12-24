package com.pixel.player.data.service.auto

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AutoPagingTest {

    @Test
    fun `pages map to offsets and unbounded legacy requests are capped`() {
        assertThat(AutoPage.of(page = 2, pageSize = 20)).isEqualTo(AutoPage(offset = 40, limit = 20))
        assertThat(AutoPage.of(page = 0, pageSize = Int.MAX_VALUE))
            .isEqualTo(AutoPage(offset = 0, limit = AutoPage.MAX_PAGE_SIZE, isCut = true))
        assertThat(AutoPage.of(page = -3, pageSize = 0))
            .isEqualTo(AutoPage(offset = 0, limit = AutoPage.MAX_PAGE_SIZE, isCut = true))
        assertThat(AutoPage.of(page = Int.MAX_VALUE, pageSize = Int.MAX_VALUE).offset).isEqualTo(Int.MAX_VALUE)
    }

    @Test
    fun `pages larger than the cap follow each other without a gap`() {
        val items = (1..450).toList()

        val pages = (0..2).map { page -> AutoPage.of(page, pageSize = 1_000).slice(items) }

        assertThat(pages.flatten()).isEqualTo(items)
    }

    @Test
    fun `search results are read page by page from one cached result list`() {
        val cache = AutoSearchCache<String>()
        val results = (1..7).map { "item$it" }
        cache.put(browserKey = "auto:10", query = "road", results = results)

        val cached = cache.get(browserKey = "auto:10", query = " road ")!!
        val pages = (0..3).map { page -> AutoPage.of(page, pageSize = 3).slice(cached) }

        assertThat(pages).containsExactly(
            listOf("item1", "item2", "item3"),
            listOf("item4", "item5", "item6"),
            listOf("item7"),
            emptyList<String>(),
        ).inOrder()
    }

    @Test
    fun `search results belong to the browser that searched`() {
        val cache = AutoSearchCache<String>(maxEntries = 2)
        cache.put("auto:10", "road", listOf("a"))
        cache.put("other:11", "road", listOf("b"))
        cache.put("auto:10", "queen", listOf("c"))

        assertThat(cache.get("other:11", "road")).containsExactly("b")
        assertThat(cache.get("auto:10", "queen")).containsExactly("c")
        // Oldest search was evicted.
        assertThat(cache.get("auto:10", "road")).isNull()
    }

    @Test
    fun `queue window keeps the started song with lead-in and a bounded size`() {
        assertThat(autoQueueWindow(size = 50, index = 10, maxSize = 20, leadIn = 5)).isEqualTo(5 until 25)
        assertThat(autoQueueWindow(size = 50, index = 2, maxSize = 20, leadIn = 5)).isEqualTo(0 until 20)
        assertThat(autoQueueWindow(size = 50, index = 48, maxSize = 20, leadIn = 5)).isEqualTo(30 until 50)
        assertThat(autoQueueWindow(size = 8, index = 7, maxSize = 20, leadIn = 5)).isEqualTo(0 until 8)
        assertThat(autoQueueWindow(size = 0, index = 0)).isEmpty()
    }
}
