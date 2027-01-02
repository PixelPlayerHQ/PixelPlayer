package com.pixel.player.desktop.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.language.appLanguage
import dev.nucleusframework.launcher.windows.TaskbarIconSource
import dev.nucleusframework.launcher.windows.ThumbnailToolbarButton
import dev.nucleusframework.launcher.windows.WindowsThumbnailToolbar
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

/** Previous, play or pause, and next below the picture of the window [hwnd] in the taskbar of Windows. */
@Composable
internal fun TaskbarButtons(app: AppState, hwnd: Long) {
    val playback by app.player.state.collectAsState()
    val library by app.library.state.collectAsState()
    val hasSong = playback.current != null
    val canPlay = hasSong || library.trackCount > 0
    val isDark = isSystemInDarkTheme()
    var icons by remember { mutableStateOf<Map<Glyph, String>?>(null) }
    var isThere by remember(hwnd) { mutableStateOf(false) }
    LaunchedEffect(isDark) { icons = withContext(Dispatchers.IO) { writeIcons(if (isDark) Color.White else Color.Black) } }
    val drawn = icons ?: return

    fun buttons() = listOf(
        ThumbnailToolbarButton(PREVIOUS, Strings.PreviousSong, TaskbarIconSource.FromFile(drawn.getValue(Glyph.Previous)), enabled = hasSong),
        if (playback.isPlaying) {
            ThumbnailToolbarButton(PLAY, Strings.Pause, TaskbarIconSource.FromFile(drawn.getValue(Glyph.Pause)))
        } else {
            ThumbnailToolbarButton(PLAY, Strings.Play, TaskbarIconSource.FromFile(drawn.getValue(Glyph.Play)), enabled = canPlay)
        },
        ThumbnailToolbarButton(NEXT, Strings.NextSong, TaskbarIconSource.FromFile(drawn.getValue(Glyph.Next)), enabled = hasSong),
    )
    LaunchedEffect(hwnd) {
        // The window has no button in the taskbar before it is on the screen.
        repeat(ATTEMPTS) {
            isThere = WindowsThumbnailToolbar.setButtons(hwnd, buttons()) { id ->
                when (id) {
                    PREVIOUS -> app.player.previous()
                    PLAY -> app.togglePlay()
                    NEXT -> app.player.next()
                }
            }
            if (isThere) return@LaunchedEffect
            delay(ATTEMPT_MS)
        }
    }
    DisposableEffect(hwnd) { onDispose { WindowsThumbnailToolbar.unregister(hwnd) } }
    LaunchedEffect(isThere, playback.isPlaying, hasSong, canPlay, drawn, appLanguage) {
        if (isThere) WindowsThumbnailToolbar.updateButtons(hwnd, buttons())
    }
}

/** The glyphs as files, which is how the taskbar takes them. */
private fun writeIcons(color: Color): Map<Glyph, String> {
    val folder = Files.createDirectories(Path.of(System.getProperty("java.io.tmpdir"), "pixelplayer-taskbar"))
    return listOf(Glyph.Previous, Glyph.Play, Glyph.Pause, Glyph.Next).associateWith { glyph ->
        val file = folder.resolve("${glyph.name}-${if (color == Color.White) "light" else "dark"}.ico")
        if (!Files.exists(file)) Files.write(file, icon(glyph, color))
        file.toString()
    }
}

/** An icon file with one picture, a PNG. */
private fun icon(glyph: Glyph, color: Color): ByteArray {
    val picture = ImageBitmap(ICON_PX, ICON_PX)
    val side = ICON_PX.toFloat()
    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(picture), Size(side, side)) {
        with(glyph) { draw(color, side * 0.8f, Offset(side * 0.1f, side * 0.1f)) }
    }
    val png = checkNotNull(Image.makeFromBitmap(picture.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)).bytes
    return ByteBuffer.allocate(ICON_HEAD + png.size).order(ByteOrder.LITTLE_ENDIAN)
        .putShort(0).putShort(1).putShort(1)
        .put(ICON_PX.toByte()).put(ICON_PX.toByte()).putShort(0).putShort(1).putShort(32).putInt(png.size).putInt(ICON_HEAD)
        .put(png).array()
}

private const val PREVIOUS = 0
private const val PLAY = 1
private const val NEXT = 2
private const val ATTEMPTS = 10
private const val ATTEMPT_MS = 500L
private const val ICON_PX = 32
private const val ICON_HEAD = 6 + 16
