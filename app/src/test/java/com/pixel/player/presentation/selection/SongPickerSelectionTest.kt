package com.pixel.player.presentation.selection

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SongPickerSelectionTest {

    @Test
    fun `songs stay in the order they were ticked`() {
        val selection = SongPickerSelection(listOf("9", "4"))

        listOf("7", "1", "30", "2").forEach { selection.set(it, isPicked = true) }
        selection.set("7", isPicked = true)

        assertThat(selection.ids).containsExactly("9", "4", "7", "1", "30", "2").inOrder()
    }

    @Test
    fun `songs that are gone drop out without moving the others`() {
        val selection = SongPickerSelection(listOf("d", "b", "c", "a"))

        selection.retainAll(setOf("a", "b", "d"))

        assertThat(selection.ids).containsExactly("d", "b", "a").inOrder()
    }
}
