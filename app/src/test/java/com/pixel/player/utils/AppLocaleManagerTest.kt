package com.pixel.player.utils

import android.app.LocaleManager
import android.content.ComponentCallbacks
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import com.pixel.player.data.preferences.AppLanguage
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkAll
import io.mockk.verify
import java.util.Locale
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

// Resources.updateConfiguration is deprecated, but it is what AppLocaleManager calls.
@Suppress("DEPRECATION")
class AppLocaleManagerTest {

    private val originalDefaultLocale: Locale = Locale.getDefault()
    private var storedTag: String? = null

    private val editor = mockk<SharedPreferences.Editor> {
        every { putString(any(), any()) } answers {
            storedTag = secondArg()
            self as SharedPreferences.Editor
        }
        every { remove(any()) } answers {
            storedTag = null
            self as SharedPreferences.Editor
        }
        every { apply() } just Runs
    }
    private val preferences = mockk<SharedPreferences> {
        every { edit() } returns editor
        every { getString(any(), any()) } answers { storedTag ?: secondArg() }
    }
    private val applicationResources = mockk<Resources>(relaxed = true)
    private val callbacks = slot<ComponentCallbacks>()

    // The ViewModels get the application context; setup passes the activity, whose
    // applicationContext is the same application.
    private val applicationContext = mockk<Context>(relaxed = true) {
        every { getSharedPreferences(any(), any()) } returns preferences
        every { resources } returns applicationResources
        every { registerComponentCallbacks(capture(callbacks)) } just Runs
    }

    @BeforeEach
    fun setUp() {
        every { applicationContext.applicationContext } returns applicationContext
        val systemLocales = mockk<LocaleList> {
            every { get(0) } returns Locale.US
        }
        val systemConfiguration = mockk<Configuration> {
            every { locales } returns systemLocales
        }
        mockkStatic(Resources::class)
        every { Resources.getSystem() } returns mockk {
            every { configuration } returns systemConfiguration
        }
    }

    @AfterEach
    fun tearDown() {
        Locale.setDefault(originalDefaultLocale)
        unmockkAll()
    }

    @Test
    fun `applying a language updates the application resources and default locale right away`() {
        Locale.setDefault(Locale.US)

        AppLocaleManager.applyLanguage(applicationContext, "tr")

        assertEquals("tr", storedTag)
        assertEquals(Locale.forLanguageTag("tr"), Locale.getDefault())
        verify(exactly = 1) { applicationResources.updateConfiguration(any(), any()) }
    }

    @Test
    fun `applying the system language restores the device locale on the application resources`() {
        storedTag = "tr"
        Locale.setDefault(Locale.forLanguageTag("tr"))

        AppLocaleManager.applyLanguage(applicationContext, AppLanguage.SYSTEM.tag)

        assertEquals(AppLanguage.SYSTEM.tag, storedTag)
        assertEquals(Locale.US, Locale.getDefault())
        verify(exactly = 1) { applicationResources.updateConfiguration(any(), any()) }
    }

    @Test
    fun `a later configuration change re-applies the chosen language to the application resources`() {
        AppLocaleManager.applyLanguage(applicationContext, "de")
        // A rotation resets the process configuration, and with it the default locale.
        Locale.setDefault(Locale.US)

        callbacks.captured.onConfigurationChanged(Configuration())

        assertEquals(Locale.GERMAN, Locale.getDefault())
        verify(exactly = 2) { applicationResources.updateConfiguration(any(), any()) }
    }

    @Test
    fun `the device region comes from the system languages and not from the app language`() {
        AppLocaleManager.applyLanguage(applicationContext, "de")
        val languages = listOf(Locale.forLanguageTag("eo"), Locale.forLanguageTag("tr-TR"), Locale.US)
        val deviceLocales = mockk<LocaleList> {
            every { size() } returns languages.size
            every { get(any<Int>()) } answers { languages[firstArg()] }
        }
        val deviceConfiguration = mockk<Configuration> { every { locales } returns deviceLocales }
        every { Resources.getSystem() } returns mockk { every { configuration } returns deviceConfiguration }

        assertEquals("TR", AppLocaleManager.deviceRegion(applicationContext))
    }

    @Test
    fun `changing the language again does not register another configuration listener`() {
        AppLocaleManager.applyLanguage(applicationContext, "de")
        AppLocaleManager.applyLanguage(applicationContext, "fr")

        verify(exactly = 1) { applicationContext.registerComponentCallbacks(any()) }
        callbacks.captured.onConfigurationChanged(Configuration())
        assertEquals(Locale.FRENCH, Locale.getDefault())
    }

    /** Android 13 and later: the system keeps the app's locales, here in [systemTags]. */
    private var systemTags = ""

    private fun keepLanguageInSystem(): LocaleManager {
        fun localesOf(tags: String) = mockk<LocaleList> {
            every { isEmpty } returns tags.isEmpty()
            every { get(0) } returns tags.takeIf { it.isNotEmpty() }?.let(Locale::forLanguageTag)
            every { toLanguageTags() } returns tags
        }
        mockkStatic(LocaleList::class)
        every { LocaleList.forLanguageTags(any()) } answers { localesOf(firstArg()) }
        val localeManager = mockk<LocaleManager> {
            every { applicationLocales } answers { localesOf(systemTags) }
            every { applicationLocales = any() } answers { systemTags = firstArg<LocaleList>().toLanguageTags() }
        }
        every { applicationContext.getSystemService(LocaleManager::class.java) } returns localeManager
        mockkObject(AppLocaleManager)
        every { AppLocaleManager.isKeptBySystem } returns true
        return localeManager
    }

    @Test
    fun `on Android 13 a language is handed to the system and read back from it`() {
        keepLanguageInSystem()

        AppLocaleManager.applyLanguage(applicationContext, "tr")

        assertEquals("tr", systemTags)
        assertEquals("tr", AppLocaleManager.currentLanguageTag(applicationContext))
        assertNull(storedTag)
        verify(exactly = 0) { applicationResources.updateConfiguration(any(), any()) }

        // Changed on the app's language page of the system settings.
        systemTags = "id-ID"
        assertEquals("in", AppLocaleManager.currentLanguageTag(applicationContext))
    }

    @Test
    fun `a language stored by an older Android version moves to the system once`() {
        keepLanguageInSystem()
        storedTag = "tr"

        AppLocaleManager.moveStoredLanguageToSystem(applicationContext)
        assertEquals("tr", systemTags)
        assertNull(storedTag)

        systemTags = ""
        AppLocaleManager.moveStoredLanguageToSystem(applicationContext)
        assertEquals("", systemTags)
    }

    @Test
    fun `a stored language does not replace one chosen in the system settings`() {
        keepLanguageInSystem()
        storedTag = "tr"
        systemTags = "de"

        AppLocaleManager.moveStoredLanguageToSystem(applicationContext)

        assertEquals("de", systemTags)
        assertNull(storedTag)
    }
}
