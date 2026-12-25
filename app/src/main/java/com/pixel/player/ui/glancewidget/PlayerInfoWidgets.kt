package com.pixel.player.ui.glancewidget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.ui.unit.DpSize
import androidx.glance.GlanceId
import androidx.glance.action.Action
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.actionStartActivity
import com.pixel.player.MainActivity
import com.pixel.player.data.model.PlayerInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Where [com.pixel.player.data.service.PlayerWidgetUpdater] shows the player. */
internal interface PlayerWidgetBoard {
    suspend fun isAnyPlaced(): Boolean

    /** What the widgets were given last. */
    suspend fun stored(): PlayerInfo

    /** Stores [playerInfo] and draws every placed widget again; throws when not all of them could be. */
    suspend fun show(playerInfo: PlayerInfo)
}

/** Every widget drawn from the shared [PlayerInfoStateDefinition]. */
internal class PlayerInfoWidgets(private val context: Context) : PlayerWidgetBoard {

    private class Entry(
        val widget: GlanceAppWidget,
        val receiver: Class<out PlayerInfoWidgetReceiver>,
        /** The covers the widget draws at a size, to have them ready. */
        val covers: (DpSize) -> WidgetCoverShapes,
    )

    private class Placed(val entry: Entry, val id: GlanceId)

    private val manager = GlanceAppWidgetManager(context)

    override suspend fun isAnyPlaced(): Boolean = withContext(Dispatchers.IO) {
        entries.any { appWidgetIds(it).isNotEmpty() }
    }

    override suspend fun stored(): PlayerInfo = PlayerInfoStateDefinition.of(context).data.first()

    override suspend fun show(playerInfo: PlayerInfo): Unit = withContext(Dispatchers.IO) {
        val placed = entries.flatMap { entry ->
            appWidgetIds(entry).toList().mapNotNull { id ->
                // Removed a moment ago.
                runCatching { manager.getGlanceIdBy(id) }.getOrNull()?.let { Placed(entry, it) }
            }
        }
        preloadCovers(playerInfo, placed)
        PlayerInfoStateDefinition.of(context).updateData { playerInfo }
        var failure: Exception? = null
        placed.forEach {
            try {
                it.entry.widget.update(context, it.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                failure = e
            }
        }
        failure?.let { throw it }
    }

    private fun appWidgetIds(entry: Entry): IntArray =
        AppWidgetManager.getInstance(context)
            ?.getAppWidgetIds(ComponentName(context, entry.receiver))
            ?: IntArray(0)

    /** Gives the covers a moment, so that they come with the title. Slower ones follow by themselves. */
    private suspend fun preloadCovers(playerInfo: PlayerInfo, placed: List<Placed>) {
        val current = playerInfo.albumArt?.let(WidgetCover::of)
        val queue = playerInfo.queue.mapNotNull { it.albumArtUri }.distinct().map(WidgetCover::at)
        val density = context.resources.displayMetrics.density
        val requests = placed
            .flatMapTo(HashSet()) { widget -> manager.getAppWidgetSizes(widget.id).map(widget.entry.covers) }
            .flatMap { shapes ->
                val currentRequest = shapes.current?.let { shape -> current?.let { widgetCoverRequest(it, shape, density) } }
                val queueRequests = shapes.queue
                    ?.let { shape -> queue.map { widgetCoverRequest(it, shape, density) } }
                    .orEmpty()
                listOfNotNull(currentRequest) + queueRequests
            }
            .distinctBy { it.key }
        withTimeoutOrNull(PRELOAD_TIMEOUT_MS) {
            requests.map { WidgetCovers.preload(context, it) }.joinAll()
        }
    }

    private companion object {
        const val PRELOAD_TIMEOUT_MS = 300L

        val entries = listOf(
            Entry(PixelPlayerGlanceWidget(), PixelPlayerGlanceWidgetReceiver::class.java, ::playerWidgetCovers),
            Entry(BarWidget4x1(), BarWidget4x1Receiver::class.java) { WidgetCoverShapes(BarMetrics.COVER_SHAPE) },
            Entry(ControlWidget4x2(), ControlWidget4x2Receiver::class.java) {
                WidgetCoverShapes(controlMetrics(it).coverShape)
            },
            Entry(GridWidget2x2(), GridWidget2x2Receiver::class.java) { WidgetCoverShapes(gridCoverShape(it)) },
            Entry(LyricsWidget(), LyricsWidgetReceiver::class.java) { size ->
                WidgetCoverShapes(LYRICS_COVER_SHAPE.takeIf { showsLyricsCover(size) })
            },
            Entry(PillWidget(), PillWidgetReceiver::class.java, ::pillCovers),
            Entry(PillWidgetWide(), PillWidgetWideReceiver::class.java, ::pillCovers),
        )

        fun pillCovers(size: DpSize): WidgetCoverShapes {
            val dimensions = resolvePillDimensions(size)
            return WidgetCoverShapes(dimensions.coverShape.takeIf { dimensions.showCover })
        }
    }
}

/** Opens the app on the full player, like the playback notification does. */
internal fun openPlayerAction(context: Context): Action = actionStartActivity(
    Intent(context, MainActivity::class.java)
        .setAction("com.pixel.player.action.OPEN_PLAYER")
        .putExtra("ACTION_SHOW_PLAYER", true)
        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
)
