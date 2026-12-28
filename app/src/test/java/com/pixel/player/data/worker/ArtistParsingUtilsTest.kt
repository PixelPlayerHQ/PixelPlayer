package com.pixel.player.data.worker

import com.pixel.player.data.preferences.UserPreferencesRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ArtistParsingUtilsTest {

    @Test
    fun `unbracketed features are recognized and title extraction can be disabled`() {
        assertEquals(listOf("Artist A", "Artist B"), collectArtistNames("Artist A", "Track feat. Artist B", listOf("&")))
        assertEquals(listOf("Artist A"), collectArtistNames("Artist A", "Track feat. Artist B", listOf("&"), extractFromTitle = false))
    }

    @Test
    fun `album artist credits group under their first artist`() {
        val delimiters = UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS
        val words = UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS
        assertEquals("1tbsp", primaryAlbumArtistName("1tbsp feat. Beaks", delimiters, words))
        assertEquals("1tbsp", primaryAlbumArtistName("1tbsp feat. MC Pânico", delimiters, words))
        assertEquals("Marshmello", primaryAlbumArtistName("Marshmello x Bastille", delimiters, words))
        assertEquals("AC/DC", primaryAlbumArtistName("AC/DC", delimiters, words))
        assertEquals("Simon & Garfunkel", primaryAlbumArtistName("Simon & Garfunkel", delimiters, words))
        assertEquals("Various Artists", primaryAlbumArtistName("Various Artists", delimiters, words))
        assertEquals(null, primaryAlbumArtistName("<unknown>", delimiters, words))
        assertEquals(null, primaryAlbumArtistName("  ", delimiters, words))
    }

    @Test
    fun `producer credits in titles are not featured artists`() {
        assertEquals(
            listOf("Artist A"),
            collectArtistNames("Artist A", "Track (prod. Producer)", listOf("&"), UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS)
        )
    }

    @Test
    fun `embedded punctuation stays intact even with old separators`() {
        val delimiters = listOf("/", ";", ",", "+", "&")
        listOf("AC/DC", "+44", "R&B", "Earth, Wind & Fire", "Tyler, The Creator", "Of Mice & Men", "Simon & Garfunkel").forEach { name ->
            assertEquals(listOf(name), collectArtistNames(name, "Track", delimiters))
        }
    }

    @Test
    fun `protected bands can collaborate without losing their names`() {
        assertEquals(
            listOf("AC/DC", "Earth, Wind & Fire", "Guest"),
            collectArtistNames("AC/DC & Earth, Wind & Fire", "Track (feat. Guest)", listOf("/", ",", "&"))
        )
    }

    @Test
    fun `spaced slash and plus still work when explicitly enabled`() {
        assertEquals(listOf("Artist A", "Artist B", "Artist C"), collectArtistNames("Artist A / Artist B + Artist C", "Track", listOf("/", "+")))
    }

    @Test
    fun `empty separators never split a name into characters`() {
        assertEquals(listOf("Artist"), collectArtistNames("Artist", "Track", listOf(""), listOf("")))
    }

    @Test
    fun `defaults recognize collaborations without splitting ordinary words in names`() {
        val chars = UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS
        val words = UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS
        assertEquals(listOf("Man with a Mission"), collectArtistNames("Man with a Mission", "Track", chars, words))
        assertEquals(listOf("Marshmello", "Bastille"), collectArtistNames("Marshmello x Bastille", "Track", chars, words))
    }

    @Test
    fun `repeated credits differing only in case create one artist`() {
        assertEquals(listOf("Drake"), collectArtistNames("Drake; DRAKE", "Track (feat. drake)", listOf(";")))
    }

    @Test
    fun `a credit repeated with Arabic vowel signs creates one artist`() {
        assertEquals(listOf("محمد"), collectArtistNames("محمد; مُحَمَّد", "Track (feat. مُحمد)", listOf(";")))
    }

    @Test
    fun `literal plus signs in artist names survive while spaced plus separates artists`() {
        val result = collectArtistNames(
            rawArtistNames = listOf("t+pazolite + Camellia", "+44", "C++"),
            title = "Track (feat. XX+YY + Z)",
            artistDelimiters = listOf("+", "&")
        )

        assertEquals(listOf("t+pazolite", "Camellia", "+44", "C++", "XX+YY", "Z"), result)
    }

    @Test
    fun `choosePreferredArtistName prefers media store when it contains more artists`() {
        val result =
            choosePreferredArtistName(
                localArtistName = "Calvin Harris",
                mediaStoreArtistName = "Calvin Harris, Pharrell Williams, Katy Perry, Big Sean, Funk Wav",
                artistDelimiters = listOf(",", "&"),
                wordDelimiters = emptyList()
            )

        assertEquals(
            "Calvin Harris, Pharrell Williams, Katy Perry, Big Sean, Funk Wav",
            result
        )
    }

    @Test
    fun `choosePreferredArtistName preserves richer local metadata when media store is reduced to primary`() {
        val result =
            choosePreferredArtistName(
                localArtistName = "Calvin Harris, Pharrell Williams, Katy Perry",
                mediaStoreArtistName = "Calvin Harris",
                artistDelimiters = listOf(",", "&"),
                wordDelimiters = emptyList()
            )

        assertEquals("Calvin Harris, Pharrell Williams, Katy Perry", result)
    }

    @Test
    fun `collectArtistNames merges title features without duplicating existing artists`() {
        val result =
            collectArtistNames(
                rawArtistName = "Calvin Harris, Pharrell Williams",
                title = "Feels (feat. Katy Perry & Big Sean)",
                artistDelimiters = listOf(",", "&"),
                wordDelimiters = listOf("feat."),
                extractFromTitle = true
            )

        assertEquals(
            listOf("Calvin Harris", "Pharrell Williams", "Katy Perry", "Big Sean"),
            result
        )
    }

    @Test
    fun `collectArtistNames splits the reporter artist string with configured delimiters`() {
        val result =
            collectArtistNames(
                rawArtistName = "-M-, Toumani Diabaté, Sidiki Diabate, Fatoumata Diawara & Oxmo Puccino",
                title = "Bal de Bamako",
                artistDelimiters = listOf(",", "&"),
                wordDelimiters = emptyList(),
                extractFromTitle = false
            )

        assertEquals(
            listOf(
                "-M-",
                "Toumani Diabaté",
                "Sidiki Diabate",
                "Fatoumata Diawara",
                "Oxmo Puccino"
            ),
            result
        )
    }

    @Test
    fun `collectArtistNames preserves and splits every repeated artist tag value`() {
        val result =
            collectArtistNames(
                rawArtistNames = listOf(
                    "Primary Artist",
                    "Guest Artist & Another Guest",
                    "primary artist"
                ),
                title = "Track",
                artistDelimiters = listOf("&"),
                wordDelimiters = emptyList(),
                extractFromTitle = false
            )

        assertEquals(
            listOf("Primary Artist", "Guest Artist", "Another Guest"),
            result
        )
    }
}
