package com.pixel.player.presentation.screens

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class LibraryScrollRestoreTest {

    @Test
    fun `an empty list waits for its items instead of losing the saved position`() {
        assertThat(step(savedIndex = 480, itemCount = 0)).isEqualTo(ScrollRestoreStep.WAIT)
    }

    @Test
    fun `the saved item is scrolled to as soon as the list has it`() {
        assertThat(step(savedIndex = 480, itemCount = 481)).isEqualTo(ScrollRestoreStep.SCROLL)
    }

    @Test
    fun `a list the user scrolled while it loaded is not moved`() {
        assertThat(step(savedIndex = 480, itemCount = 5_000, isScrolled = true)).isEqualTo(ScrollRestoreStep.KEEP)
        assertThat(step(savedIndex = 480, itemCount = 20, isScrolled = true)).isEqualTo(ScrollRestoreStep.KEEP)
    }

    @Test
    fun `an unloaded first page does not hide an item added meanwhile`() {
        val firstItem = FirstItemTracker()
        firstItem.isReplacedBy("a")

        assertThat(firstItem.isReplacedBy(null)).isFalse()
        assertThat(firstItem.isReplacedBy("a")).isFalse()
        assertThat(firstItem.isReplacedBy(null)).isFalse()
        assertThat(firstItem.isReplacedBy("new")).isTrue()
    }

    private fun step(savedIndex: Int, itemCount: Int, isScrolled: Boolean = false) =
        scrollRestoreStep(savedIndex, itemCount, isScrolled)
}
