package com.pixel.player.presentation.youtube

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.pixel.player.di.DispatcherProvider
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** As in a process that has not started a WebView: after the one with the sign-in page was killed. */
class YouTubeSignInTracesTest {

    @TempDir
    lateinit var dataDir: File

    private val context = mockk<Context>()
    private val cookies get() = File(dataDir, "app_webview/Default/Cookies")
    private val httpCache get() = File(dataDir, "cache/WebView/Default/index")
    private val covers get() = File(dataDir, "cache/covers/a.jpg")

    @BeforeEach
    fun setUp() {
        every { context.dataDir } returns dataDir
        every { context.cacheDir } returns File(dataDir, "cache")
        every { context.noBackupFilesDir } returns File(dataDir, "no_backup").apply { mkdirs() }
        listOf(cookies, httpCache, covers).forEach { file ->
            file.parentFile?.mkdirs()
            file.writeText("a")
        }
    }

    @Test
    fun `what a killed sign-in left is deleted and nothing else`() = runTest {
        traces().leaveMarker()
        cookies.parentFile?.mkdirs()
        cookies.writeText("SAPISID")
        assertThat(YouTubeSignInTraces.areLeft(context)).isTrue()

        traces().clear()

        assertThat(cookies.exists()).isFalse()
        assertThat(httpCache.exists()).isFalse()
        assertThat(covers.exists()).isTrue()
        assertThat(YouTubeSignInTraces.areLeft(context)).isFalse()
    }

    @Test
    fun `without a marker nothing is touched`() = runTest {
        traces().clear()

        assertThat(cookies.exists()).isTrue()
    }

    @Test
    fun `an open page is left alone until it closes`() = runTest {
        val traces = traces()
        traces.onPageOpened()
        traces.leaveMarker()

        traces.clear()
        assertThat(cookies.exists()).isTrue()

        traces.onPageClosed()
        advanceUntilIdle()
        assertThat(cookies.exists()).isFalse()
        assertThat(YouTubeSignInTraces.areLeft(context)).isFalse()
    }

    private fun TestScope.traces(): YouTubeSignInTraces {
        val dispatcher = StandardTestDispatcher(testScheduler)
        return YouTubeSignInTraces(
            context = context,
            scope = this,
            dispatchers = object : DispatcherProvider {
                override val main = dispatcher
                override val io = dispatcher
                override val default = dispatcher
            }
        )
    }
}
