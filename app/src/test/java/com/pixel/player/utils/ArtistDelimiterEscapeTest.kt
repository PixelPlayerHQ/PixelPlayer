package com.pixel.player.utils

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ArtistDelimiterEscapeTest {

    @Test
    fun `one or two backslashes keep a delimiter in the name`() {
        listOf("""Hall\, Oates; Daryl""", """Hall\\, Oates; Daryl""").forEach { tag ->
            assertEquals(listOf("Hall, Oates", "Daryl"), tag.splitArtistsByDelimiters(listOf(";", ","), emptyList()))
        }
    }

    @Test
    fun `a backslash that is a delimiter still splits`() {
        assertEquals(
            listOf("Artist1", "Artist2"),
            """Artist1\Artist2""".splitArtistsByDelimiters(listOf("\\", ","), emptyList())
        )
    }

    @Test
    fun `the shown credit has no escapes but keeps other backslashes`() {
        assertEquals("Hall, Oates", formatArtistCredit("""Hall\, Oates""", listOf("Hall, Oates")))
        assertEquals("""AC\DC""", formatArtistCredit("""AC\DC""", listOf("""AC\DC""")))
    }
}
