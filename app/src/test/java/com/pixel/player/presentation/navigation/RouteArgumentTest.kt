package com.pixel.player.presentation.navigation

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.net.URLDecoder

class RouteArgumentTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "folder_playlist:/storage/emulated/0/Music/100% Hits",
            "Jazz+Funk",
            "50%2B50",
            "R&B / Soul?=#1",
            "Türkçe Rock"
        ]
    )
    fun `a route carries any text as one argument that is decoded once`(value: String) {
        val routes = mapOf(
            Screen.PlaylistDetail.route to Screen.PlaylistDetail.createRoute(value),
            Screen.GenreDetail.route to Screen.GenreDetail.createRoute(value),
            Screen.AudioBookmarkFolder.route to Screen.AudioBookmarkFolder.createRoute(value),
            Screen.EditTransition.route to Screen.EditTransition.createRoute(value)
        )

        routes.forEach { (pattern, route) ->
            val argument = route.removePrefix(pattern.substringBefore('{'))
            // None of these may reach Navigation's pattern matching as they are.
            assertThat(argument).doesNotContainMatch("[/?&#+ ]")
            assertThat(URLDecoder.decode(argument, "UTF-8")).isEqualTo(value)
        }
    }
}
