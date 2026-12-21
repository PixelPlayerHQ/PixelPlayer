package com.lostf1sh.pixelplayeross.ui.glancewidget

import android.content.Context
import android.content.Intent
import androidx.glance.GlanceId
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

    /** The placed instances of each player widget, looked up once per update pass. */
    class ActiveWidgets internal constructor(
        internal val byWidget: List<Pair<GlanceAppWidget, List<GlanceId>>>
    ) {
        val count: Int get() = byWidget.sumOf { it.second.size }
        val isEmpty: Boolean get() = byWidget.all { it.second.isEmpty() }
    }

    suspend fun activeWidgets(context: Context): ActiveWidgets {
        val manager = GlanceAppWidgetManager(context)
        return ActiveWidgets(widgets.map { widget -> widget to manager.getGlanceIds(widget.javaClass) })
    }

    /**
     * Stores [playerInfo] when given, then redraws every placed player widget. Returns how many
     * were redrawn.
     */
    suspend fun updateAll(
        context: Context,
        playerInfo: PlayerInfo? = null,
        active: ActiveWidgets? = null
    ): Int {
        val placed = active ?: activeWidgets(context)
        if (playerInfo != null) {
            // One DataStore backs every widget, whatever the id: write it once, not per widget.
            placed.byWidget.firstNotNullOfOrNull { it.second.firstOrNull() }?.let { id ->
                updateAppWidgetState(context, PlayerInfoStateDefinition, id) { playerInfo }
            }
        }
        placed.byWidget.forEach { (widget, ids) -> ids.forEach { id -> widget.update(context, id) } }
        return placed.count
    }
}

/** Opens the app on the full player, like the playback notification does. */
internal fun openPlayerAction(context: Context): Action = actionStartActivity(
    Intent(context, MainActivity::class.java)
        .setAction("com.pixel.player.action.OPEN_PLAYER")
        .putExtra("ACTION_SHOW_PLAYER", true)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
)
