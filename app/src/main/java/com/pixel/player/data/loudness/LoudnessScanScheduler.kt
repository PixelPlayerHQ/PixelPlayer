package com.pixel.player.data.loudness

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.di.AppScope
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** A running scan: [done] of [total] songs checked. */
data class LoudnessScanProgress(val done: Int, val total: Int) {
    val fraction: Float get() = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
}

/**
 * Keeps the loudness scan in step with "Analyze loudness of untagged songs": a daily run while
 * charging when it is on, nothing when it is off (including after a backup restore flips it).
 */
@Singleton
class LoudnessScanScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val workManagerLazy: Lazy<WorkManager>,
    private val userPreferencesRepository: UserPreferencesRepository,
    @AppScope private val scope: CoroutineScope,
) {
    private val started = AtomicBoolean(false)

    fun start() {
        if (!started.compareAndSet(false, true)) return
        scope.launch {
            userPreferencesRepository.loudnessAnalysisEnabledFlow.collect { enabled ->
                val workManager = workManagerLazy.get()
                if (enabled) {
                    workManager.enqueueUniquePeriodicWork(
                        PERIODIC_WORK_NAME,
                        ExistingPeriodicWorkPolicy.KEEP,
                        PeriodicWorkRequestBuilder<LoudnessScanWorker>(1, TimeUnit.DAYS)
                            .setConstraints(
                                Constraints.Builder()
                                    .setRequiresCharging(true)
                                    .setRequiresBatteryNotLow(true)
                                    .build()
                            )
                            .build()
                    )
                } else {
                    workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
                    workManager.cancelUniqueWork(IMMEDIATE_WORK_NAME)
                }
            }
        }
    }

    /** Starts a scan now, without waiting for the charger. A running scan is left alone. */
    fun scanNow() {
        workManagerLazy.get().enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<LoudnessScanWorker>()
                .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                .build()
        )
    }

    /** Whether a scan asked for with [scanNow] is held back by a low battery. */
    val isWaitingForBattery: Flow<Boolean> = flow {
        emitAll(
            workManagerLazy.get().getWorkInfosForUniqueWorkFlow(IMMEDIATE_WORK_NAME).map { infos ->
                infos.any { it.state == WorkInfo.State.ENQUEUED } && isBatteryLow()
            }
        )
    }.distinctUntilChanged()

    fun isBatteryLow(): Boolean =
        context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getBooleanExtra(BatteryManager.EXTRA_BATTERY_LOW, false) == true

    /** Progress of whichever scan is running, or null when none is. */
    val progress: Flow<LoudnessScanProgress?> = flow {
        val workManager = workManagerLazy.get()
        emitAll(
            combine(
                workManager.getWorkInfosForUniqueWorkFlow(IMMEDIATE_WORK_NAME),
                workManager.getWorkInfosForUniqueWorkFlow(PERIODIC_WORK_NAME),
            ) { immediate, periodic ->
                (immediate + periodic).firstOrNull { it.state == WorkInfo.State.RUNNING }?.let { info ->
                    LoudnessScanProgress(
                        done = info.progress.getInt(LoudnessScanWorker.KEY_DONE, 0),
                        total = info.progress.getInt(LoudnessScanWorker.KEY_TOTAL, 0),
                    )
                }
            }
        )
    }.distinctUntilChanged()

    private companion object {
        const val PERIODIC_WORK_NAME = "loudness_scan_periodic"
        const val IMMEDIATE_WORK_NAME = "loudness_scan_now"
    }
}
