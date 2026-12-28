package com.pixel.player.data.database

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SearchQueryBuilderTest {

    private fun match(text: String, name: String) = SearchQueryBuilder.NameMatcher(text).match(name)

    @Test
    fun `a name matches better the closer it is to the search`() {
        assertThat(match("summer", "summer")).isEqualTo(NameMatch.EXACT)
        assertThat(match("summer", "summertime sadness")).isEqualTo(NameMatch.START)
        assertThat(match("summer", "the last summer")).isEqualTo(NameMatch.WORD_START)
        assertThat(match("summer", "midsummer")).isEqualTo(NameMatch.ANYWHERE)
        assertThat(match("summer", "winter")).isNull()
    }

    @Test
    fun `a later word counts although the text is inside an earlier one`() {
        assertThat(match("art", "smart heart (art)")).isEqualTo(NameMatch.WORD_START)
        assertThat(match("aa", "xaaa")).isEqualTo(NameMatch.ANYWHERE)
    }

    @Test
    fun `words in another order still match`() {
        assertThat(match("rhapsody bohemian", "bohemian rhapsody")).isEqualTo(NameMatch.ANYWHERE)
        assertThat(match("rhapsody queen", "bohemian rhapsody")).isNull()
    }

    @Test
    fun `text without letters is looked for as it is`() {
        assertThat(match("%", "100% pure love")).isEqualTo(NameMatch.ANYWHERE)
        assertThat(match("+", "plain")).isNull()
        assertThat(match("(live", "yellow (live)")).isEqualTo(NameMatch.WORD_START)
    }

    @Test
    fun `the best matches of a list come first and equal ones stay in order`() {
        val names = listOf("rainy gym", "gym b", "gym a", "gym")

        assertThat(SearchQueryBuilder.filter(names, "gym") { it })
            .containsExactly("gym", "gym b", "gym a", "rainy gym").inOrder()
    }

    @Test
    fun `wildcards in the search are ordinary characters in the pattern`() {
        assertThat(SearchQueryBuilder.wordStartPattern("a*b?[c")).endsWith("]a[*]b[?][[]c*")
    }
}
