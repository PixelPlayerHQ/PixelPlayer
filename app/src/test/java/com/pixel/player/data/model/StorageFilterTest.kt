package com.pixel.player.data.model

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class StorageFilterTest {
    @Test
    fun `stepping through the filters shows each of them once`() {
        val steps = generateSequence(StorageFilter.ALL) { it.next(hideLocalMedia = false) }
            .take(StorageFilter.entries.size + 1).toList()

        assertThat(steps.toSet()).containsExactlyElementsIn(StorageFilter.entries)
        assertThat(steps.last()).isEqualTo(StorageFilter.ALL)
    }

    @Test
    fun `without local songs every step changes what is shown`() {
        for (filter in StorageFilter.entries) {
            val next = filter.next(hideLocalMedia = true)

            assertThat(next.withoutLocalMedia()).isNotEqualTo(filter.withoutLocalMedia())
        }
    }
}
