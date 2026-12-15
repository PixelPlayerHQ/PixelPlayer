package com.lostf1sh.pixelplayeross.data.update

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import com.google.common.truth.Truth.assertThat
import io.mockk.Called
import io.mockk.EqMatcher
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.mockkStatic
import io.mockk.unmockkConstructor
import io.mockk.unmockkStatic
import io.mockk.verify
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class UpdateNotificationsTest {
    private val context = mockk<Context>(relaxed = true)
    private val packageManager = mockk<PackageManager>()
    private val confirmIntent = mockk<Intent>()
    private val manager = mockk<NotificationManager>(relaxUnitFun = true)
    private val notification = Notification()
    private val installer = ActivityInfo().apply {
        packageName = "system.installer"
        name = "system.installer.ConfirmActivity"
        exported = true
    }

    @BeforeEach
    fun setUp() {
        mockkStatic(PendingIntent::class)
        mockkConstructor(NotificationCompat.Builder::class)
        every { anyConstructed<NotificationCompat.Builder>().build() } returns notification
        every { context.packageManager } returns packageManager
        every { context.getSystemService(NotificationManager::class.java) } returns manager
        every { context.getSystemService(Context.NOTIFICATION_SERVICE) } returns manager
        every { manager.areNotificationsEnabled() } returns true
        every { manager.getNotificationChannel(any()) } returns mockk {
            every { importance } returns NotificationManager.IMPORTANCE_DEFAULT
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkConstructor(NotificationCompat.Builder::class)
        unmockkStatic(PendingIntent::class)
    }

    @Test
    fun `confirmation notification targets the resolved system installer on a copy of the intent`() {
        every { confirmIntent.resolveActivityInfo(packageManager, PackageManager.MATCH_SYSTEM_ONLY) } returns installer
        val explicitIntent = mockk<Intent>()
        val prompt = mockk<PendingIntent>()
        mockkConstructor(Intent::class) {
            every {
                constructedWith<Intent>(EqMatcher(confirmIntent)).setClassName(installer.packageName, installer.name)
            } returns explicitIntent
            every { explicitIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) } returns explicitIntent
            every { PendingIntent.getActivity(any(), any(), any(), any()) } returns prompt

            assertThat(UpdateNotifications.showInstallConfirmation(context, confirmIntent)).isTrue()

            verify { explicitIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            verify {
                PendingIntent.getActivity(
                    context, any(), explicitIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
            verify { anyConstructed<NotificationCompat.Builder>().setContentIntent(prompt) }
            verify { manager.notify(null, any(), notification) }
        }
    }

    @Test
    fun `unresolved installer returns false without creating a pending intent or posting`() {
        assertNoConfirmation(null)
    }

    @Test
    fun `an installer activity that is not exported cannot be opened by the notification`() {
        assertNoConfirmation(installer.apply { exported = false })
    }

    private fun assertNoConfirmation(activity: ActivityInfo?) {
        every { confirmIntent.resolveActivityInfo(packageManager, PackageManager.MATCH_SYSTEM_ONLY) } returns activity

        assertThat(UpdateNotifications.showInstallConfirmation(context, confirmIntent)).isFalse()

        verify(exactly = 0) { PendingIntent.getActivity(any(), any(), any(), any()) }
        verify { manager wasNot Called }
    }
}
