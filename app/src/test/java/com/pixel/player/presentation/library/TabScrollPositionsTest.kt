package com.pixel.player.presentation.library

import androidx.compose.runtime.saveable.SaverScope
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TabScrollPositionsTest {

    private val scrolled = ScrollPosition(index = 40, offset = 12)

    @Test
    fun `a position only counts for the order it was kept in`() {
        val positions = TabScrollPositions()
        positions.keep(LIST, scrolled, order = "name")

        assertEquals(scrolled, positions.positionOf(LIST, order = "name"))
        assertEquals(ScrollPosition.Top, positions.positionOf(LIST, order = "size"))
        assertEquals(ScrollPosition.Top, positions.positionOf(GRID, order = "name"))
    }

    @Test
    fun `every page of a tab continues where the last one was left, also after a restart`() {
        val library = LibraryScrollPositions()
        library.of("ALBUMS").keep(LIST, scrolled, order = "year")
        library.of("ALBUMS").keep(GRID, ScrollPosition(3, 0))

        val restored = restart(library)

        assertEquals(scrolled, restored.of("ALBUMS").positionOf(LIST, order = "year"))
        assertEquals(ScrollPosition(3, 0), restored.of("ALBUMS").positionOf(GRID))
        assertEquals(ScrollPosition.Top, restored.of("ARTISTS").positionOf(LIST))
    }

    private fun restart(library: LibraryScrollPositions): LibraryScrollPositions {
        val saved = with(LibraryScrollPositions.Saver) { SaverScope { true }.save(library) }
        return LibraryScrollPositions.Saver.restore(saved!!)!!
    }
}
