package com.pixel.player.data.service

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import com.google.common.collect.ImmutableList
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Test

class LocalOnlyMediaNotificationProviderTest {

    @Test
    fun `a refused foreground start after the cover loaded keeps the notification and does not crash`() {
        val notification = MediaNotification(1001, mockk<Notification>())
        val notificationManager = mockk<NotificationManager>(relaxed = true)
        val context = mockk<Context> {
            every { getSystemService(NotificationManager::class.java) } returns notificationManager
        }
        // What Media3's provider calls once the cover has loaded.
        val coverLoaded = slot<MediaNotification.Provider.Callback>()
        val delegate = mockk<DefaultMediaNotificationProvider> {
            every { createNotification(any(), any(), any(), capture(coverLoaded)) } returns notification
        }
        val media3Callback = mockk<MediaNotification.Provider.Callback> {
            every { onNotificationChanged(any()) } throws IllegalStateException("not allowed")
        }
        LocalOnlyMediaNotificationProvider(context, delegate)
            .createNotification(mockk(), ImmutableList.of(), mockk(), media3Callback)

        coverLoaded.captured.onNotificationChanged(notification)

        verify(exactly = 1) { notificationManager.notify(1001, any()) }
    }
}
