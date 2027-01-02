package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import kotlin.time.TimeSource
import kotlinx.coroutines.delay

/** A line that says what happened, with an [action] that takes it back or goes on from it. */
class Notice(val text: String, val action: String? = null, val onAction: () -> Unit = {})

/** The one notice of the window. A new one takes the place of the one before. */
@Stable
class Notices {
    var current: Notice? by mutableStateOf(null)
        private set

    fun show(notice: Notice) {
        current = notice
    }

    fun dismiss() {
        current = null
    }
}

/** Shows the notice for a while over the lower edge of the library. Time stands still while the pointer or the keyboard is on it. */
@Composable
fun NoticeHost(notices: Notices) {
    val floating = rememberFloating(notices.current, FloatingMotion.Notice) ?: return
    val notice = floating.value
    val palette = LocalPalette.current
    val interactions = remember(notice) { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    var isFocused by remember(notice) { mutableStateOf(false) }
    val left = remember(notice) { longArrayOf(if (notice.action == null) PLAIN_MS else ACTION_MS) }
    LaunchedEffect(notice, isHovered, isFocused, floating.isLeaving) {
        if (isHovered || isFocused || floating.isLeaving) return@LaunchedEffect
        val start = TimeSource.Monotonic.markNow()
        try {
            delay(left[0])
            notices.dismiss()
        } finally {
            left[0] -= start.elapsedNow().inWholeMilliseconds
        }
    }
    Box(Modifier.fillMaxSize().padding(bottom = LocalMetrics.current.footer + 16.dp), Alignment.BottomCenter) {
        Row(
            Modifier
                .then(floating.modifier())
                .hoverable(interactions)
                .onFocusChanged { isFocused = it.hasFocus }
                .dropShadow(NoticeShape, NoticeShadow)
                .drawBehind { drawRoundRect(palette[ColorRole.Ink], cornerRadius = CornerRadius(15.dp.toPx())) }
                .widthIn(max = 560.dp)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            Arrangement.spacedBy(20.dp),
            Alignment.CenterVertically,
        ) {
            val color = ColorRole.Surface.producer()
            Label(
                notice.text, NoticeText, color,
                Modifier.weight(1f, fill = false).semantics { liveRegion = LiveRegionMode.Polite },
                maxLines = 2,
            )
            if (notice.action != null) {
                val act = {
                    notices.dismiss()
                    notice.onAction()
                }
                Label(notice.action, NoticeAction, color, Modifier.control(act, color, feedback = Feedback.None))
            }
        }
    }
}

private const val PLAIN_MS = 2_700L
private const val ACTION_MS = 6_000L
private val NoticeText = Type.Menu.copy(lineHeight = 19.sp)
private val NoticeAction = Type.TabSelected.copy(fontSize = 14.sp, textDecoration = TextDecoration.Underline)
private val NoticeShape = RoundedCornerShape(15.dp)
private val NoticeShadow = Shadow(radius = 20.dp, color = Color.Black.copy(alpha = 0.2f), offset = DpOffset(0.dp, 5.dp))
