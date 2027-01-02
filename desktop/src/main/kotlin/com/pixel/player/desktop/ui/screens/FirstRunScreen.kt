package com.pixel.player.desktop.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.library.canReadFolder
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.LocalWindowDrag
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.captionStart
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.appearing
import com.pixel.player.desktop.ui.components.veiled
import dev.nucleusframework.window.tao.taoPayload
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The whole window while there is neither a folder nor a server. */
@Composable
fun FirstRunScreen(app: AppState) {
    val scope = rememberCoroutineScope()
    val folders = remember(app, scope) { FolderIntake(app, scope) }
    Box(
        Modifier
            .fillMaxSize()
            .dragAndDropTarget({ it.taoPayload?.files?.isNotEmpty() == true }, folders)
            .dropOutline(folders.isDraggedOver),
    ) {
        Header()
        Welcome(folders, onChoose = { scope.launch { app.pickFolder()?.let { folders.add(listOf(it)) } } }, onServer = app.servers::startAdding)
    }
}

/** Takes folders from the dialog and from drops. What is not a folder that can be read stays out. */
@Stable
internal class FolderIntake(private val app: AppState, private val scope: CoroutineScope) : DragAndDropTarget {
    var isDraggedOver by mutableStateOf(false)
        private set
    var problem: String? by mutableStateOf(null)
        private set

    suspend fun add(paths: List<String>) {
        problem = null
        val folders = withContext(Dispatchers.IO) { paths.filter { Files.isDirectory(Path.of(it)) } }
        if (folders.isEmpty()) {
            problem = Strings.DropFoldersOnly
            return
        }
        // The screen ends with the first folder that is added, so all of them are checked before.
        val (readable, locked) = withContext(Dispatchers.IO) { folders.partition(::canReadFolder) }
        locked.firstOrNull()?.let { problem = Strings.cannotRead(Path.of(it).fileName?.toString() ?: it) }
        readable.forEach(app.library::addFolder)
    }

    override fun onEntered(event: DragAndDropEvent) {
        isDraggedOver = true
    }

    override fun onExited(event: DragAndDropEvent) {
        isDraggedOver = false
    }

    override fun onEnded(event: DragAndDropEvent) {
        isDraggedOver = false
    }

    override fun onDrop(event: DragAndDropEvent): Boolean {
        isDraggedOver = false
        val paths = event.taoPayload?.files.orEmpty()
        if (paths.isEmpty()) return false
        scope.launch { add(paths) }
        return true
    }
}

@Composable
private fun Header() {
    Box(Modifier.fillMaxWidth().height(HeaderHeight).then(LocalWindowDrag.current)) {
        Row(
            if (Host.isMac) {
                // As high as the room of the traffic lights, whose middle it shares.
                Modifier.padding(start = WindowMetrics.TrafficLights.width + 18.dp).height(WindowMetrics.TrafficLights.height)
            } else {
                Modifier.padding(start = captionStart(18.dp)).fillMaxHeight()
            },
            Arrangement.spacedBy(8.dp),
            Alignment.CenterVertically,
        ) {
            Icon(Glyph.Logo, 29.dp, ColorRole.Primary.producer())
            Label(Strings.AppName, Type.Wordmark.copy(fontSize = 18.sp), ColorRole.Ink)
        }
    }
}

@Composable
private fun Welcome(folders: FolderIntake, onChoose: () -> Unit, onServer: () -> Unit) {
    val window = LocalMetrics.current.window
    val width = window.width.value
    val title = Type.FirstRun.copy(fontSize = (width * 0.051f).coerceIn(46f, 85f).sp)
    val cluster = minOf(window.width * 0.43f, window.height * 0.74f, 660.dp)
    val inner = minOf(window.width * 0.84f, 1480.dp)
    val body = TextStyle(fontSize = (width * 0.014f).coerceIn(16f, 22f).sp, lineHeight = 1.48.em)
    Box(Modifier.fillMaxSize().padding(top = HeaderHeight, bottom = 40.dp), Alignment.Center) {
        Row(Modifier.width(inner), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).then(appearing(ColorRole.Shell, 6.dp, 135))) {
                Label(Strings.FirstRunTitle, title, ColorRole.Ink, maxLines = 2)
                Label(
                    Strings.FirstRunText,
                    Type.Body.merge(body),
                    ColorRole.Text,
                    Modifier.padding(top = 23.dp, bottom = 34.dp).widthIn(max = 370.dp),
                    maxLines = 4,
                )
                FlowRow(Modifier, Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        Strings.ChooseFolder,
                        onChoose,
                        ColorRole.OnPrimary.producer(),
                        glyph = Glyph.Folders,
                        fill = ColorRole.Primary.producer(),
                        height = 54.dp,
                        padding = 26.dp,
                        iconSize = 23.dp,
                        gap = 12.dp,
                        style = Type.Action.copy(fontSize = 17.sp),
                    )
                    PillButton(
                        Strings.AddServer,
                        onServer,
                        ColorRole.Ink.producer(),
                        height = 54.dp,
                        padding = 20.dp,
                        style = Type.Action.copy(fontSize = 17.sp),
                    )
                }
                val problem = folders.problem
                Label(
                    problem ?: Strings.DropHint,
                    Type.Body,
                    if (problem != null) ColorRole.Accent else ColorRole.Muted,
                    Modifier.padding(top = 16.dp).widthIn(max = 400.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    maxLines = 3,
                )
            }
            // Half of the row, or what the pictures need: then the text gives way.
            Box(Modifier.width(maxOf(inner / 2, cluster)), Alignment.CenterEnd) { CoverCluster(Modifier.size(cluster).then(growing())) }
        }
    }
}

/** The pictures come after the words, as one. */
@Composable
private fun growing(): Modifier {
    val light = remember { AnimatedFloat(if (Motion.isReduced) 1f else 0f) }
    val way = remember { AnimatedFloat(if (Motion.isReduced) 1f else 0f) }
    LaunchedEffect(Unit) {
        launch { way.animateTo(1f, Motion.enter(180, after = 40)) }
        light.animateTo(1f, Motion.fade(180, after = 40))
    }
    return Modifier.veiled(ColorRole.Shell.producer()) { light.value }.graphicsLayer {
        scaleX = lerp(0.975f, 1f, way.value)
        scaleY = scaleX
    }
}

/** A dashed line 20 inside the window while folders are held over it. */
@Composable
private fun Modifier.dropOutline(isOn: Boolean): Modifier {
    val palette = LocalPalette.current
    val light = animateFloatAsState(if (isOn) 1f else 0f, Motion.react)
    return drawWithCache {
        val line = 3.dp.toPx()
        val inset = 20.dp.toPx() - line / 2
        val dashes = Stroke(line, pathEffect = PathEffect.dashPathEffect(floatArrayOf(line * 2.5f, line * 1.5f)))
        onDrawWithContent {
            drawContent()
            if (light.value > 0f) drawRoundRect(
                palette[ColorRole.Primary],
                Offset(inset, inset),
                Size(size.width - inset * 2, size.height - inset * 2),
                CornerRadius(12.dp.toPx()),
                dashes,
                light.value,
            )
        }
    }
}

private val HeaderHeight = WindowMetrics.FirstRunHeader
