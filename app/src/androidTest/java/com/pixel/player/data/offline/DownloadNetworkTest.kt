package com.pixel.player.data.offline

import android.content.Context
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadNetworkTest {
    class IdleWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
        override fun doWork(): Result = Result.success()
    }

    /** WorkManager builds the request again from its database, where defaults could come back. */
    @Test
    fun savedDownloadWorkAcceptsNetworksWithoutInternetAndVpns() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(context)
        val workManager = WorkManager.getInstance(context)
        val work = OneTimeWorkRequestBuilder<IdleWorker>()
            .setConstraints(CloudOfflineRepository.onAnyNetwork().build())
            .build()
        workManager.enqueue(work).result.get()

        val constraints = workManager.getWorkInfoById(work.id).get()!!.constraints

        // Tells this work from that of earlier versions.
        assertThat(constraints.requiredNetworkType).isEqualTo(NetworkType.NOT_REQUIRED)
        val request = constraints.requiredNetworkRequest!!
        assertThat(request.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)).isFalse()
        assertThat(request.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)).isFalse()
        assertThat(request.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)).isFalse()
    }
}
