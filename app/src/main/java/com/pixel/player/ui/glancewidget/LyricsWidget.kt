package com.pixel.player.ui.glancewidget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.pixel.player.R
import com.pixel.player.data.model.PlayerInfo
import com.pixel.player.utils.titleLabel
import kotlinx.coroutines.flow.first

/**
 * Lyrics widget: the line playing now in large type, the next one under it, with the song's
 * artwork and a play/pause button. Lines come from [LyricsWidgetLineStore], written by
 * [LyricsWidgetUpdater]; everything else from the shared [PlayerInfo].
 */
class LyricsWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PlayerInfoStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val lineStore = LyricsWidgetLineStore.of(context)
        val initialLines = lineStore.data.first()
        provideContent {
            val playerInfo = currentState<PlayerInfo>()
            val lines by lineStore.data.collectAsState(initialLines)
            val albumColors = remember(playerInfo.themeColors) { playerInfo.themeColors?.toGlanceColorProviders() }
            if (albumColors != null) {
                GlanceTheme(colors = albumColors) { LyricsWidgetContent(context, playerInfo, lines) }
            } else {
                GlanceTheme { LyricsWidgetContent(context, playerInfo, lines) }
            }
        }
    }
}

class LyricsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = LyricsWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        LyricsWidgetUpdater.requestRefresh()
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        LyricsWidgetUpdater.requestRefresh()
    }
}

@Composable
private fun LyricsWidgetContent(context: Context, playerInfo: PlayerInfo, lines: LyricsWidgetLines) {
    val size = LocalSize.current
    val colors = GlanceTheme.colors
    val isIdle = playerInfo.songTitle.isEmpty()
    // The player state names untitled songs in the user's language; the lines keep the raw title.
    val linesMatchSong = context.resources.titleLabel(lines.songTitle) == playerInfo.songTitle
    val roomy = size.height >= ROOMY_HEIGHT

    val (current, next) = when {
        isIdle -> context.getString(R.string.widget_lyrics_idle) to ""
        // Lyrics only load with playback, so while nothing plays there is nothing to wait for.
        !linesMatchSong && !playerInfo.isPlaying -> context.getString(R.string.widget_lyrics_idle) to ""
        !linesMatchSong -> "" to ""
        !lines.hasLyrics -> context.getString(R.string.widget_lyrics_none) to ""
        else -> lines.current.ifEmpty { INSTRUMENTAL_MARK } to lines.next
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(colors.surface)
            .cornerRadius(28.dp)
            .padding(16.dp)
            .clickable(openPlayerAction(context))
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AlbumArtImage(
                modifier = GlanceModifier.size(40.dp),
                bitmapData = playerInfo.albumArtBitmapData,
                albumArtUri = playerInfo.albumArtUri,
                size = 40.dp,
                context = context,
                cornerRadius = 12.dp
            )
            Spacer(GlanceModifier.width(10.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = playerInfo.songTitle.ifEmpty { context.getString(R.string.app_name) },
                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = colors.onSurface),
                    maxLines = 1
                )
                if (playerInfo.artistName.isNotEmpty()) {
                    Text(
                        text = playerInfo.artistName,
                        style = TextStyle(fontSize = 12.sp, color = colors.onSurfaceVariant),
                        maxLines = 1
                    )
                }
            }
            Spacer(GlanceModifier.width(8.dp))
            PlayPauseButton(
                modifier = GlanceModifier.size(40.dp),
                isPlaying = playerInfo.isPlaying,
                backgroundColor = colors.primary,
                iconColor = colors.onPrimary,
                cornerRadius = if (playerInfo.isPlaying) 12.dp else 20.dp
            )
        }

        Spacer(GlanceModifier.height(if (roomy) 14.dp else 8.dp))

        Column(
            modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = current,
                style = TextStyle(
                    fontSize = if (roomy) 22.sp else 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface
                ),
                maxLines = if (roomy) 3 else 2
            )
            if (next.isNotEmpty()) {
                Spacer(GlanceModifier.height(6.dp))
                Text(
                    text = next,
                    style = TextStyle(
                        fontSize = if (roomy) 16.sp else 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurfaceVariant
                    ),
                    maxLines = if (roomy) 2 else 1
                )
            }
        }
    }
}

private const val INSTRUMENTAL_MARK = "♪"
private val ROOMY_HEIGHT = 200.dp
