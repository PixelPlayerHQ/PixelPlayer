package com.pixel.player.utils

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import java.util.Locale

class TextFoldingTest {

    @Test
    fun `case and accents do not matter`() {
        assertEquals("beyonce", foldText("Beyoncé"))
        assertEquals("motorhead", foldText("MOTÖRHEAD"))
        assertEquals("sigur ros - agaetis byrjun", foldText("Sigur Rós - Ágætis byrjun"))
        assertEquals(foldText("οδοσ"), foldText("Οδός"))
        assertEquals("alt-j", foldText("Alt-J"))
    }

    @Test
    fun `typographic marks are the ones a keyboard has`() {
        assertEquals("guns n' roses", foldText("Guns N’ Roses"))
        assertEquals("\"weird al\" yankovic", foldText("“Weird Al” Yankovic"))
        assertEquals("jay-z", foldText("JAY\u2010Z"))
        assertEquals("?donde estas?", foldText("¿Dónde Estás?"))
        assertEquals("!ay carmela!", foldText("¡Ay Carmela!"))
    }

    @Test
    fun `composed and decomposed spellings are equal`() {
        assertEquals(foldText("Beyonc\u00E9"), foldText("Beyonce\u0301"))
        assertEquals(foldText("\uD55C\uAD6D"), foldText("\u1112\u1161\u11AB\u1100\u116E\u11A8"))
    }

    @Test
    fun `both Turkish i letters fold to i in every device language`() {
        val previous = Locale.getDefault()
        try {
            for (language in listOf("tr", "en")) {
                Locale.setDefault(Locale.forLanguageTag(language))
                assertEquals("ibrahim tatlises", foldText("İbrahim Tatlıses"))
                assertEquals("isik", foldText("IŞIK"))
                assertEquals("isik", foldText("ışık"))
                assertEquals("indie", foldText("INDIE"))
            }
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun `marks that change the letter stay`() {
        assertNotEquals(foldText("カ"), foldText("ガ"))
        assertNotEquals(foldText("กน"), foldText("กิน"))
        assertEquals("мой", foldText("Мой"))
        assertEquals("елка", foldText("Ёлка"))
    }
}
