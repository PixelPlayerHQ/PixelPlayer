package com.pixel.player.presentation.components

import androidx.compose.ui.unit.LayoutDirection
import com.pixel.player.data.model.SyncedWord
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class LyricsTextLayoutTest {

    @Test
    fun `words follow the script of the lyrics`() {
        assertEquals(LayoutDirection.Rtl, readingDirection("مرحبا يا صديقي"))
        assertEquals(LayoutDirection.Rtl, readingDirection("שלום עולם"))
        assertEquals(LayoutDirection.Rtl, readingDirection("سلام دوست من"))
        assertEquals(LayoutDirection.Ltr, readingDirection("Hello darkness my"))
        assertEquals(LayoutDirection.Ltr, readingDirection("君の名は"))
    }

    @Test
    fun `digits and punctuation in front do not decide the direction`() {
        assertEquals(LayoutDirection.Rtl, readingDirection("(2) \"مرحبا\" hello"))
        assertEquals(LayoutDirection.Ltr, readingDirection("99… problems مرحبا"))
        assertNull(readingDirection("1, 2, 3!"))
        assertNull(readingDirection(""))
    }

    @Test
    fun `words fill a row up to its width`() {
        assertEquals(listOf(0..1, 2..2), wrapWords(intArrayOf(40, 50, 30), gapPx = 10, maxWidthPx = 100))
        assertEquals(listOf(0..0, 1..2), wrapWords(intArrayOf(40, 50, 30), gapPx = 10, maxWidthPx = 99))
    }

    @Test
    fun `every wrapped row starts with the direction of its paragraph`() {
        val wrapped = WrappedLyricText("أهلا hello", wraps = intArrayOf(5), directionMark = '\u200F')

        assertEquals("أهلا\n\u200Fhello", wrapped.text)
    }

    @Test
    fun `syllables keep their place in an unspaced line that wraps`() {
        val cluster = buildClusterText(
            listOf("夜", "に", "駆け", "る").mapIndexed { index, word ->
                SyncedWord(time = index * 100, word = word, startsNewWord = index == 0)
            }
        )

        // One wrap between two syllables and one inside the third.
        val wrapped = cluster.brokenAt(intArrayOf(1, 3))

        assertEquals("夜\nに駆\nける", wrapped.text)
        assertArrayEquals(intArrayOf(0, 2, 3, 6), wrapped.syllableStarts)
        assertEquals("る", wrapped.text.substring(wrapped.syllableStarts[3], wrapped.syllableEnd(3)))
    }
}
