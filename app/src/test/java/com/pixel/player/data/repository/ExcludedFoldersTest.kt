package com.pixel.player.data.repository

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExcludedFoldersTest {
    private val allowed = MutableStateFlow(emptySet<String>())
    private val blocked = MutableStateFlow(emptySet<String>())
    private val libraryFolders = MutableStateFlow(listOf(ROOT, "$ROOT/Music", "$ROOT/WhatsApp/Audio"))

    @Test
    fun `excluding a folder and including it again changes the hidden folders at once`() = runTest {
        val hidden = collectHiddenFolders()

        blocked.value = setOf("$ROOT/WhatsApp")
        runCurrent()
        blocked.value = emptySet()
        runCurrent()

        assertEquals(listOf(emptySet(), setOf("$ROOT/WhatsApp/Audio"), emptySet<String>()), hidden)
    }

    @Test
    fun `a folder that a scan adds is hidden only below an excluded one`() = runTest {
        blocked.value = setOf("$ROOT/WhatsApp")
        val hidden = collectHiddenFolders()

        libraryFolders.value += "$ROOT/Music/New Album"
        runCurrent()
        assertEquals(setOf("$ROOT/WhatsApp/Audio"), hidden.last())

        libraryFolders.value += "$ROOT/WhatsApp/Voice Notes"
        runCurrent()
        assertEquals(setOf("$ROOT/WhatsApp/Audio", "$ROOT/WhatsApp/Voice Notes"), hidden.last())
    }

    @Test
    fun `an included folder inside an excluded storage root stays visible`() = runTest {
        blocked.value = setOf(ROOT)
        allowed.value = setOf("$ROOT/Music")

        assertEquals(setOf(ROOT, "$ROOT/WhatsApp/Audio"), collectHiddenFolders().last())
    }

    private fun TestScope.collectHiddenFolders(): List<Set<String>> {
        val hidden = mutableListOf<Set<String>>()
        backgroundScope.launch {
            excludedFolders(allowed, blocked) { libraryFolders }.toList(hidden)
        }
        runCurrent()
        return hidden
    }

    private companion object {
        const val ROOT = "/storage/emulated/0"
    }
}
