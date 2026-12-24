package com.pixel.player.data.service.tile

import android.content.Context
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.pixel.player.R
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.service.SleepTimerCommands
import com.pixel.player.data.service.SleepTimerFormat
import com.pixel.player.data.service.SleepTimerRequest
import com.pixel.player.data.service.SleepTimerSession
import com.pixel.player.data.service.SleepTimerSession.Timer
import com.pixel.player.utils.AppLocaleManager
import com.pixel.player.di.AppScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Quick Settings tile for the sleep timer. A tap starts the last duration the user picked
 * (30 minutes before the first one) or cancels whatever timer is running; the subtitle counts
 * the minutes down while the shade is open. While nothing plays, the tap leaves a
 * [SleepTimerRequest] that starts with the music.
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

    /** The tile is often unbound right after a tap. */
    @Inject
    @AppScope
    lateinit var appScope: CoroutineScope

    private var listeningScope: CoroutineScope? = null
    private var startMinutes = SleepTimerCommands.DEFAULT_MINUTES

    override fun onStartListening() {
        super.onStartListening()
        listeningScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        listeningScope = scope
        scope.launch {
            combine(
                session.timer,
                userPreferencesRepository.lastSleepTimerMinutesFlow,
                userPreferencesRepository.sleepTimerRequestFlow
            ) { timer, lastMinutes, request ->
                Triple(timer, lastMinutes ?: SleepTimerCommands.DEFAULT_MINUTES, request)
            }.collectLatest { (timer, lastMinutes, request) ->
                startMinutes = lastMinutes
                if (timer == null && request?.isValid(System.currentTimeMillis()) == true) {
                    render(timer, lastMinutes, isRequested = true)
                    delay(request.expiresAtMillis - System.currentTimeMillis())
                }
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
        val timer = session.timer.value
        val minutes = startMinutes
        appScope.launch(Dispatchers.Main) {
            val request = userPreferencesRepository.sleepTimerRequestFlow.first()
            when {
                timer != null -> session.dispatchCommand(SleepTimerCommands.ACTION_CANCEL)
                request?.isValid(System.currentTimeMillis()) == true ->
                    userPreferencesRepository.setSleepTimerRequest(null)
                !session.dispatchCommand(SleepTimerCommands.ACTION_START, minutes) ->
                    userPreferencesRepository.setSleepTimerRequest(
                        SleepTimerRequest.of(minutes, System.currentTimeMillis())
                    )
            }
        }
    }

    private fun render(timer: Timer?, lastMinutes: Int, isRequested: Boolean = false) {
        val tile = qsTile ?: return
        val now = System.currentTimeMillis()
        tile.label = getString(R.string.tile_sleep_timer)
        when (timer) {
            null -> if (isRequested) {
                tile.state = Tile.STATE_ACTIVE
                tile.subtitle = getString(R.string.tile_sleep_timer_requested_subtitle)
            } else {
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
}
