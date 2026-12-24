package com.pixel.player.utils

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import com.pixel.player.data.preferences.FAST_FLAGS_PREFS_NAME
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import java.util.Locale
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class InterfaceScaleTest {

    private val originalDefaultLocale: Locale = Locale.getDefault()
    private var storedScale: Int? = null
    private var storedLanguage: String? = null

    private val flags = mockk<SharedPreferences> {
        every { getInt(any(), any()) } answers { storedScale ?: secondArg() }
    }
    private val languagePreferences = mockk<SharedPreferences> {
        every { getString(any(), any()) } answers { storedLanguage ?: secondArg() }
    }
    private val override = slot<Configuration>()
    private val wrapped = mockk<Context>()
    private val base = mockk<Context> {
        every { getSharedPreferences(any(), any()) } returns languagePreferences
        every { getSharedPreferences(FAST_FLAGS_PREFS_NAME, any()) } returns flags
        every { resources } returns mockk {
            every { configuration } returns Configuration().apply { densityDpi = 420 }
        }
        every { createConfigurationContext(capture(override)) } returns wrapped
    }

    @AfterEach
    fun tearDown() = Locale.setDefault(originalDefaultLocale)

    @Test
    fun `the interface size scales the density and leaves the window size to the system`() {
        storedScale = 120

        assertSame(wrapped, InterfaceScale.wrapActivityContext(base))

        assertEquals(504, override.captured.densityDpi)
        assertEquals(Configuration.SCREEN_WIDTH_DP_UNDEFINED, override.captured.screenWidthDp)
        assertEquals(Configuration.SMALLEST_SCREEN_WIDTH_DP_UNDEFINED, override.captured.smallestScreenWidthDp)
    }

    @Test
    fun `a language of the app and the interface size share one override`() {
        storedScale = 90
        storedLanguage = "de"

        InterfaceScale.wrapActivityContext(base)

        assertEquals(378, override.captured.densityDpi)
        assertEquals(Locale.GERMAN, Locale.getDefault())
    }
}
