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
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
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
    private val channel = MutableStateFlow<UpdateChannel?>(UpdateChannel.STABLE)

    @Test
    fun `an update found in the background replaces an earlier up to date answer`() = runTest {
        coEvery { releaseSource.latest(any()) } returnsMany listOf(INSTALLED, NEWER)
        val manager = manager()
        manager.checkNow()
        runCurrent()
        assertThat(manager.status.value).isInstanceOf(UpdateStatus.UpToDate::class.java)

        val announced = manager.checkInBackground()

        assertThat(announced).isEqualTo(NEWER)
        assertThat(manager.status.value).isEqualTo(UpdateStatus.Available(NEWER, requiresReinstall = false))
    }

    @Test
    fun `an update of the channel the user just left is neither offered nor announced`() = runTest {
        val slowAnswer = CompletableDeferred<AppRelease?>()
        coEvery { releaseSource.latest(UpdateChannel.STABLE) } coAnswers { slowAnswer.await() }
        coEvery { releaseSource.latest(UpdateChannel.ALPHA) } returns null
        val manager = manager()
        val backgroundCheck = async { manager.checkInBackground() }
        runCurrent()
        manager.setChannel(UpdateChannel.ALPHA)
        runCurrent()
        // Back to the status the background check started from.
        manager.dismiss()

        slowAnswer.complete(NEWER)

        assertThat(backgroundCheck.await()).isNull()
        assertThat(manager.status.value).isEqualTo(UpdateStatus.Idle)
    }

    private fun TestScope.manager(): AppUpdateManager {
        val context = mockk<Context>()
        every { context.packageName } returns AppReleaseSource.PUBLISHED_PACKAGE
        every { context.cacheDir } returns cacheDir
        // An unmocked PackageInfo reports version code 0.
        every { context.packageManager.getPackageInfo(any<String>(), any<Int>()) } returns PackageInfo()
        val preferences = mockk<UserPreferencesRepository>()
        every { preferences.updateChannelFlow } returns channel
        coEvery { preferences.setUpdateChannel(any()) } answers { channel.value = firstArg() }
        every { preferences.updateAutoCheckFlow } returns flowOf(true)
        return AppUpdateManager(context, releaseSource, preferences, { OkHttpClient() }, backgroundScope)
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
