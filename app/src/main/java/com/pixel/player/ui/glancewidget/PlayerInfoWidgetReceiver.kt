package com.pixel.player.ui.glancewidget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import com.pixel.player.data.service.PlayerWidgetUpdater

/** Receiver of a widget drawn from the shared [PlayerInfoStateDefinition]. */
abstract class PlayerInfoWidgetReceiver(
    override val glanceAppWidget: GlanceAppWidget
) : GlanceAppWidgetReceiver() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        // The player writes no state while no widget is placed, so a new one starts with an old song.
        PlayerWidgetUpdater.refreshRunning()
    }
}
