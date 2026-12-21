package com.lostf1sh.pixelplayeross.ui.glancewidget

import android.content.Context
import android.content.Intent
import androidx.glance.action.Action
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.state.updateAppWidgetState
import com.lostf1sh.pixelplayeross.MainActivity
import com.lostf1sh.pixelplayeross.data.model.PlayerInfo

/** Every widget drawn from the shared [PlayerInfoStateDefinition]. */
internal object PlayerInfoWidgets {

    private val widgets: List<GlanceAppWidget> = listOf(
        PixelPlayerGlanceWidget(),
        BarWidget4x1(),
        ControlWidget4x2(),
        GridWidget2x2(),
        LyricsWidget(),
        PillWidget(),
        PillWidgetWide(),
    )

    /**
     * Stores [playerInfo] when given, then redraws every placed player widget. Returns how many
     * were redrawn.
     */
    suspend fun updateAll(context: Context, playerInfo: PlayerInfo? = null): Int {
        val manager = GlanceAppWidgetManager(context)
        var stateWritten = playerInfo == null
        var count = 0
        widgets.forEach { widget ->
            manager.getGlanceIds(widget.javaClass).forEach { id ->
                if (!stateWritten && playerInfo != null) {
                    // One DataStore backs every widget, whatever the id.
                    updateAppWidgetState(context, PlayerInfoStateDefinition, id) { playerInfo }
                    stateWritten = true
                }
                widget.update(context, id)
                count++
            }
        }
        return count
    }
}

/** Opens the app on the full player, like the playback notification does. */
internal fun openPlayerAction(context: Context): Action = actionStartActivity(
    Intent(context, MainActivity::class.java)
        .setAction("com.pixel.player.action.OPEN_PLAYER")
        .putExtra("ACTION_SHOW_PLAYER", true)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
)
