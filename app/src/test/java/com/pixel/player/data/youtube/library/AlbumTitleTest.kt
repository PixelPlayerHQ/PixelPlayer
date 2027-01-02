package com.pixel.player.data.youtube.library

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import org.junit.jupiter.api.Test

class AlbumTitleTest {

    @Test
    fun `remasters and other spellings are the same album`() {
        listOf(
            "Abbey Road" to "abbey road",
            "Abbey Road" to "Abbey Road (Remastered 2009)",
            "Abbey Road" to "Abbey Road [2019 Remaster]",
            "Homogenic" to "Homogenic (Explicit)",
            "Hello" to "Hello - Single",
            "Music for Cars" to "Music For Cars - EP",
            "Currents (Deluxe)" to "Currents (Deluxe Edition)",
            "Currents [Deluxe Version]" to "Currents (Deluxe) [Remastered]",
            "Thriller (25th Anniversary Edition)" to "Thriller (25th Anniversary)",
        ).forEach { (one, other) ->
            assertWithMessage("$one = $other").that(AlbumTitle.keyOf(one)).isEqualTo(AlbumTitle.keyOf(other))
        }
    }

    @Test
    fun `editions with other songs on them are other albums of the same name`() {
        listOf(
            "Currents" to "Currents (Deluxe Edition)",
            "Currents (Deluxe)" to "Currents (Super Deluxe)",
            "Currents" to "Currents (Expanded Edition)",
            "Thriller (25th Anniversary Edition)" to "Thriller (40th Anniversary Edition)",
            "Thriller" to "Thriller (Bonus Track Version)",
        ).forEach { (one, other) ->
            assertWithMessage("$one / $other").that(AlbumTitle.keyOf(one)).isNotEqualTo(AlbumTitle.keyOf(other))
            assertWithMessage("$one ~ $other").that(AlbumTitle.albumKeyOf(one)).isEqualTo(AlbumTitle.albumKeyOf(other))
        }
    }

    @Test
    fun `other albums and recordings never match`() {
        listOf(
            "1989" to "1989 (Taylor's Version)",
            "Weezer" to "Weezer (Green Album)",
            "Nevermind" to "Nevermind (Live)",
            "Led Zeppelin" to "Led Zeppelin II",
            "Foo" to "Foo EP",
        ).forEach { (one, other) ->
            assertWithMessage("$one / $other").that(AlbumTitle.albumKeyOf(one)).isNotEqualTo(AlbumTitle.albumKeyOf(other))
        }
    }

    @Test
    fun `a missing title names no album`() {
        listOf("", "<unknown>", "Unknown Album").forEach { assertThat(AlbumTitle.keyOf(it)).isNull() }
    }
}
