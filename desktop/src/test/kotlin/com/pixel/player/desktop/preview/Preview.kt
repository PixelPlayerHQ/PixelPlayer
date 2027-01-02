package com.pixel.player.desktop.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.LinuxHost
import com.pixel.player.desktop.MacHost
import com.pixel.player.desktop.WindowsHost
import com.pixel.player.desktop.lyrics.OnlineLyrics
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.ui.AppContent
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.AppTheme
import com.pixel.player.desktop.ui.Appearance
import com.pixel.player.desktop.ui.Captions
import com.pixel.player.desktop.ui.LocalCaptions
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.SettingsStore
import com.pixel.player.desktop.ui.WindowMode
import com.pixel.player.desktop.ui.language.Language
import com.pixel.player.desktop.ui.language.appLanguage
import com.pixel.player.desktop.ui.onShortcut
import java.nio.file.Files
import java.nio.file.Path
import kotlin.system.exitProcess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image

/**
 * One picture: a window size in dp, a theme and [arrange], which brings the app into the state to
 * show. It may move the pointer and press keys as a person would.
 */
class Shot(
    val name: String,
    val width: Int = 1280,
    val height: Int = 820,
    val isDark: Boolean = true,
    val playsWayOut: Boolean = false,
    val copies: Int = 1,
    val content: (@Composable (AppState) -> Unit)? = null,
    val arrange: Stage.() -> Unit = {},
)

/** A running app without a window, for [Shot.arrange], benchmarks and tests. Places for the pointer are those of a window that isn't mirrored. */
@OptIn(InternalComposeUiApi::class)
class Stage(
    val width: Int,
    val height: Int,
    isDark: Boolean,
    playsWayOut: Boolean = false,
    copies: Int = 1,
    private val content: (@Composable (AppState) -> Unit)? = null,
    language: Language = Language.English,
    /** The places in the tests are those of a Mac, on whichever system they run. */
    private val host: Host = MacHost,
    /** The songs of the design instead of the made-up ones. */
    mock: Path? = null,
    private val captions: Captions = if (host === MacHost) Captions() else Captions(right = if (host === WindowsHost) 138.dp else 42.dp),
) : AutoCloseable {
    private val before = Host.current

    init {
        Host.current = host
    }

    private val lyricsFolder = Files.createTempDirectory("lyrics")
    val library = SampleLibrary(mock, copies)
    val player = run {
        val current = if (playsWayOut) library.wayOut else library.track(5)
        val third = if (playsWayOut) library.track(5) else library.wayOut
        val upcoming = listOf(16, 1, -1, 10, 4, 6, 34, 25, 2, 14, 33, 21, 17, 22, 0).map { if (it < 0) third else library.track(it) }
        SamplePlayer(listOf(current) + upcoming, if (playsWayOut) 76_000 else 54_000)
    }
    val app = AppState(
        player = player,
        library = library,
        covers = SampleCovers(library, mock),
        settings = SettingsStore(null, scope).apply { update { copy(language = language.tag) } },
        lyrics = OnlineLyrics(lyricsFolder, SampleLrcLib),
        scope = scope,
        pickFolder = { "/Users/me/More music" },
        showFile = {},
        pickPlaylist = { "/Users/me/Downloads/list.m3u8" },
        pickPlaylistTarget = { "/Users/me/Downloads/$it" },
    )

    private val lifecycle = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }
    private var nanos = 0L

    init {
        app.settings.update { copy(appearance = if (isDark) Appearance.Dark else Appearance.Light, panel = PanelTab.Queue) }
    }

    val scene by lazy(LazyThreadSafetyMode.NONE) {
        ImageComposeScene(width * SCALE, height * SCALE, Density(SCALE.toFloat()), Dispatchers.Unconfined) { Content() }
    }

    /** What the window shows, for a scene of another kind. */
    @Composable
    fun Content() {
        CompositionLocalProvider(LocalLifecycleOwner provides lifecycle) {
            CompositionLocalProvider(LocalCaptions provides captions) { AppTheme(app) { content?.invoke(app) ?: AppContent(app) } }
            if (content == null && host !== MacHost) CaptionStandIns(captions)
            if (content == null && host === MacHost) {
                val toolbar = WindowMetrics.of(DpSize(width.dp, height.dp), isSidebarCollapsed = false).toolbar
                val isLibrary = app.mode == WindowMode.Library && app.hasMusic()
                TrafficLights(if (isLibrary) toolbar / 2 else WindowMetrics.TrafficLights.height / 2, isMirrored = appLanguage.isRightToLeft)
            }
        }
    }

    /** Draws the next frame, [ms] after the one before, for whoever closes it. */
    fun picture(ms: Long = 16): Image {
        nanos += ms * 1_000_000
        return scene.render(nanos)
    }

    /** The same for nobody to see. Each is 17 MB, more than a machine has until the next garbage collection. */
    fun frame(ms: Long = 16) = picture(ms).close()

    /** Lets effects run and animations end. */
    fun settle() = repeat(40) { frame(20) }

    private fun at(x: Number, y: Number) = Offset(if (appLanguage.isRightToLeft) width - x.toFloat() else x.toFloat(), y.toFloat()) * SCALE.toFloat()

    fun pointer(type: PointerEventType, x: Number, y: Number, button: PointerButton? = null, isPressed: Boolean = false, modifiers: PointerKeyboardModifiers = PointerKeyboardModifiers()) {
        scene.sendPointerEvent(
            type,
            at(x, y),
            timeMillis = nanos / 1_000_000,
            buttons = PointerButtons(isPrimaryPressed = isPressed && button != PointerButton.Secondary, isSecondaryPressed = isPressed && button == PointerButton.Secondary),
            keyboardModifiers = modifiers,
            button = button,
        )
        frame()
    }

    /** [lines] of a mouse wheel. */
    fun scroll(x: Number, y: Number, lines: Float) {
        scene.sendPointerEvent(
            PointerEventType.Scroll,
            at(x, y),
            scrollDelta = Offset(0f, lines),
            timeMillis = nanos / 1_000_000,
        )
        frame()
    }

    fun hover(x: Number, y: Number) = pointer(PointerEventType.Move, x, y)

    fun click(x: Number, y: Number, button: PointerButton = PointerButton.Primary, modifiers: PointerKeyboardModifiers = PointerKeyboardModifiers()) {
        hover(x, y)
        pointer(PointerEventType.Press, x, y, button, isPressed = true, modifiers)
        pointer(PointerEventType.Release, x, y, button, isPressed = false, modifiers)
    }

    /** As the window does it: what the content leaves goes to the shortcuts. */
    fun press(key: Key, isMeta: Boolean = false, isShift: Boolean = false, isAlt: Boolean = false, isCtrl: Boolean = false) {
        for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) {
            val event = KeyEvent(key, type, isCtrlPressed = isCtrl, isMetaPressed = isMeta, isShiftPressed = isShift, isAltPressed = isAlt)
            if (!scene.sendKeyEvent(event)) app.onShortcut(event)
            frame()
        }
    }

    override fun close() {
        scene.close()
        Host.current = before
        lyricsFolder.toFile().deleteRecursively()
    }

    companion object {
        const val SCALE = 2
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    }
}

/** Null where it isn't: it has real covers, so it stays on the machine of the designer. */
internal val DesignMock: Path? = Path.of("design/mock").takeIf { Files.exists(it) }

/** Where the system draws the buttons of the window. */
@Composable
private fun CaptionStandIns(captions: Captions) {
    Canvas(Modifier.fillMaxSize()) {
        val color = Color(0x40808080)
        drawRect(color, size = Size(captions.left.toPx(), 48.dp.toPx()))
        drawRect(color, Offset(size.width - captions.right.toPx(), 0f), Size(captions.right.toPx(), 48.dp.toPx()))
    }
}

/** Stand-ins for the native buttons, in the middle of the toolbar or at 26 without one. */
@Composable
internal fun TrafficLights(y: Dp, isMirrored: Boolean = false) {
    Canvas(Modifier.fillMaxSize()) {
        listOf(Color(0xFFFF5F57), Color(0xFFFEBC2E), Color(0xFF28C840)).forEachIndexed { index, color ->
            val x = (19 + index * 20).dp.toPx()
            drawCircle(color, 6.dp.toPx(), Offset(if (isMirrored) size.width - x else x, y.toPx()))
        }
    }
}

/**
 * Arguments: the folder for the pictures, then the names of the shots, all of them by default. A name
 * can go on with a theme, a size, a language and a system of its own: `songs@light@900x600@tr@windows`. The names of [Strips] work too, with a language.
 */
fun main(args: Array<String>) {
    val folder = Path.of(args.firstOrNull() ?: "build/preview")
    Files.createDirectories(folder)
    for (wanted in args.drop(1).ifEmpty { Shots.map { it.name } }) {
        val name = wanted.substringBefore('@')
        val options = wanted.split('@').drop(1)
        val language = options.firstNotNullOfOrNull(Language::of) ?: Language.English
        val file = folder.resolve("${wanted.replace('@', '-')}.png")
        val strip = Strips.firstOrNull { it.name == name }
        if (strip != null) {
            strip.film(file, language)
            println(wanted)
            continue
        }
        val shot = checkNotNull(Shots.firstOrNull { it.name == name }) { "No shot $name" }
        val size = options.firstOrNull { it.first().isDigit() }?.split('x')?.map(String::toInt) ?: listOf(shot.width, shot.height)
        val host = if ("windows" in options) WindowsHost else if ("linux" in options) LinuxHost else MacHost
        val isDark = if ("light" in options) false else if ("dark" in options) true else shot.isDark
        Stage(size[0], size[1], isDark, shot.playsWayOut, shot.copies, shot.content, language, host, DesignMock).use { stage ->
            stage.settle()
            shot.arrange(stage)
            stage.settle()
            val png = checkNotNull(stage.picture().encodeToData(EncodedImageFormat.PNG))
            Files.write(file, png.bytes)
            println(wanted)
        }
    }
    exitProcess(0)
}
