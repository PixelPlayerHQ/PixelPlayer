package com.pixel.player.data.update

import android.content.Context
import android.content.pm.PackageInfo
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AppUpdateManagerTest {

    @TempDir
    lateinit var cacheDir: File

    private val releaseSource = mockk<AppReleaseSource>()

    @Test
    fun `an update found in the background replaces an earlier up to date answer`() = runTest {
        coEvery { releaseSource.latest(any()) } returnsMany listOf(INSTALLED, NEWER)
        val manager = manager()
        manager.checkNow()
        runCurrent()
        assertThat(manager.status.value).isInstanceOf(UpdateStatus.UpToDate::class.java)

        manager.checkInBackground()

        assertThat(manager.status.value).isEqualTo(UpdateStatus.Available(NEWER, requiresReinstall = false))
    }

    @Test
    fun `a background check does not overwrite an answer that came in while it ran`() = runTest {
        val slowAnswer = CompletableDeferred<AppRelease?>()
        var lookups = 0
        coEvery { releaseSource.latest(any()) } coAnswers {
            if (lookups++ == 0) slowAnswer.await() else INSTALLED
        }
        val manager = manager()
        val backgroundCheck = launch { manager.checkInBackground() }
        runCurrent()
        manager.checkNow()
        runCurrent()

        slowAnswer.complete(NEWER)
        backgroundCheck.join()

        assertThat(manager.status.value).isInstanceOf(UpdateStatus.UpToDate::class.java)
    }

    private fun TestScope.manager(): AppUpdateManager {
        val context = mockk<Context>()
        every { context.packageName } returns AppReleaseSource.PUBLISHED_PACKAGE
        every { context.cacheDir } returns cacheDir
        // An unmocked PackageInfo reports version code 0.
        every { context.packageManager.getPackageInfo(any<String>(), any<Int>()) } returns PackageInfo()
        val preferences = mockk<UserPreferencesRepository>()
        every { preferences.updateChannelFlow } returns flowOf(UpdateChannel.STABLE)
        every { preferences.updateAutoCheckFlow } returns flowOf(true)
        return AppUpdateManager(context, releaseSource, preferences, OkHttpClient(), backgroundScope)
    }

    private companion object {
        val INSTALLED = release(versionCode = 0)
        val NEWER = release(versionCode = 1)

        fun release(versionCode: Long) = AppRelease(
            channel = UpdateChannel.STABLE,
            versionName = "1.0.$versionCode",
            versionCode = versionCode,
            apkUrl = "https://example.org/$versionCode.apk",
            apkSizeBytes = null,
            pageUrl = "https://example.org/$versionCode",
        )
    }
}
