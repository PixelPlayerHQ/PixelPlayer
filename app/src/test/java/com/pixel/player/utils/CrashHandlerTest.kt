package com.pixel.player.utils

import android.content.Context
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

class CrashHandlerTest {

    private val originalHandler = Thread.getDefaultUncaughtExceptionHandler()

    @AfterEach
    fun restoreHandler() {
        Thread.setDefaultUncaughtExceptionHandler(originalHandler)
    }

    @Test
    fun `the system handler still ends the process when saving the crash runs out of memory`() {
        val handled = mutableListOf<Throwable>()
        Thread.setDefaultUncaughtExceptionHandler { _, throwable -> handled += throwable }
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.getSharedPreferences(any(), any()) } throws OutOfMemoryError("while saving")
        CrashHandler.install(context)
        val crash = OutOfMemoryError("original")

        CrashHandler.uncaughtException(Thread.currentThread(), crash)

        assertThat(handled).containsExactly(crash)
    }
}
