package com.pixel.player.data.service.tile

import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pixel.player.R
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.service.SleepTimerCommands
import com.pixel.player.data.service.SleepTimerFormat
import com.pixel.player.data.service.SleepTimerReceiver
import com.pixel.player.data.service.SleepTimerSession
import com.pixel.player.data.service.SleepTimerSession.Timer
import com.pixel.player.utils.AppLocaleManager
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/**
 * Quick Settings tile for the sleep timer. A tap starts the last duration the user picked
 * (30 minutes before the first one) or cancels whatever timer is running; the subtitle counts
 * the minutes down while the shade is open.
 */
@AndroidEntryPoint
class SleepTimerTileService : TileService() {

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(newBase))
    }

    @Inject
    lateinit var session: SleepTimerSession

    @Inject
    lateinit var userPreferencesRepository: UserPreferencesRepository

    private var listeningScope: CoroutineScope? = null
    private var startMinutes = SleepTimerCommands.DEFAULT_MINUTES

    override fun onStartListening() {
        super.onStartListening()
        listeningScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        listeningScope = scope
        scope.launch {
            combine(session.timer, userPreferencesRepository.lastSleepTimerMinutesFlow) { timer, lastMinutes ->
                timer to (lastMinutes ?: SleepTimerCommands.DEFAULT_MINUTES)
            }.collectLatest { (timer, lastMinutes) ->
                startMinutes = lastMinutes
                while (true) {
                    render(timer, lastMinutes)
                    val running = (timer as? Timer.Duration)?.takeUnless { it.isPaused } ?: break
                    val remaining = running.remainingMillis(System.currentTimeMillis())
                    if (remaining <= 0L) break
                    // Wake when the displayed minute count changes.
                    delay((remaining - 1L) % 60_000L + 1L)
                }
            }
        }
    }

    override fun onStopListening() {
        listeningScope?.cancel()
        listeningScope = null
        super.onStopListening()
    }

    override fun onClick() {
        val (action, minutes) = if (session.timer.value != null) {
            SleepTimerCommands.ACTION_CANCEL to 0
        } else {
            SleepTimerCommands.ACTION_START to startMinutes
        }
        // Dispatch directly in-process when MusicService is alive; otherwise bind via privileged
        // MediaController custom command instead of calling exported MusicService.onStartCommand.
        if (!session.dispatchCommand(action, minutes)) {
            SleepTimerReceiver.dispatchThroughSession(this, action, minutes)
        }
    }

    private fun render(timer: Timer?, lastMinutes: Int) {
        val tile = qsTile ?: return
        val now = System.currentTimeMillis()
        tile.label = getString(R.string.tile_sleep_timer)
        when (timer) {
            null -> {
                tile.state = Tile.STATE_INACTIVE
                tile.subtitle = getString(R.string.tile_sleep_timer_start_subtitle, lastMinutes)
            }
            is Timer.EndOfTrack -> {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = getString(R.string.tile_sleep_timer_end_of_track_subtitle)
            }
            is Timer.Duration -> {
                tile.state = Tile.STATE_ACTIVE
                val minutesLeft = SleepTimerFormat.minutesLeft(timer.remainingMillis(now))
                tile.subtitle = getString(
                    if (timer.isPaused) {
                        R.string.tile_sleep_timer_paused_subtitle
                    } else {
                        R.string.tile_sleep_timer_remaining_subtitle
                    },
                    minutesLeft
                )
            }
        }
        tile.updateTile()
    }

    private companion object {
        const val TAG = "SleepTimerTile"
    }
}
