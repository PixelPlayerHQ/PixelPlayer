package com.pixel.player.presentation.screens

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class QuickFillGenresTest {

    @Test
    fun `a custom genre named like a built-in one is listed once`() {
        val genres = quickFillGenres(setOf("Alternative", "rock ", "Dungeon Synth"))

        assertThat(genres).containsNoDuplicates()
        assertThat(genres).containsAtLeast("Alternative", "Rock", "Dungeon Synth")
        assertThat(genres).doesNotContain("rock ")
    }

    @Test
    fun `a typed name picks the listed genre whatever its case and spaces`() {
        val genres = quickFillGenres(setOf("Dungeon Synth"))

        assertThat(genres.genreNamed(" rock ")).isEqualTo("Rock")
        assertThat(genres.genreNamed("dungeon synth")).isEqualTo("Dungeon Synth")
        assertThat(genres.genreNamed(" Zydeco ")).isEqualTo("Zydeco")
    }
}
