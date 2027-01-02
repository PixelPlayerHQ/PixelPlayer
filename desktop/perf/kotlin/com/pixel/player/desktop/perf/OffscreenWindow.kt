@file:OptIn(InternalComposeUiApi::class, InternalSkikoApi::class)

package com.pixel.player.desktop.perf

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.PlatformContext
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pixel.player.desktop.StartTrace
import dev.nucleusframework.window.tao.dispatch.TaoMainDispatcher
import dev.nucleusframework.window.tao.ffi.NativeMetalBridge
import dev.nucleusframework.window.tao.scene.GPU_RESOURCE_CACHE_LIMIT_BYTES
import dev.nucleusframework.window.tao.scene.GpuCacheRestReclaimer
import dev.nucleusframework.window.tao.scene.MetalDrawableDamage
import dev.nucleusframework.window.tao.scene.PartialRedraw
import dev.nucleusframework.window.tao.scene.TaoWindowInfo
import dev.nucleusframework.window.tao.scene.canvasLayersSceneBundle
import dev.nucleusframework.window.tao.scene.newMetalRenderExecutor
import dev.nucleusframework.window.tao.scene.purgeAtRest
import dev.nucleusframework.window.tao.scene.recordSceneToPicture
import java.util.concurrent.Callable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.impl.getPtr
import org.jetbrains.skiko.FrameDispatcher
import org.jetbrains.skiko.InternalSkikoApi

/**
 * What `TaoComposeSceneHost` of Nucleus 3.0.9 does for a window, with the same classes in the same
 * order: the scene is recorded on the main dispatcher and replayed on the render thread into the
 * drawables of a real `CAMetalLayer`, paced by the display. Only the layer is in no window.
 */
internal class OffscreenWindow(widthDp: Int, heightDp: Int) {
    /** As in Nucleus it always queues: a frame inside of what asked for it breaks Compose. */
    private val context = SupervisorJob() + TaoMainDispatcher
    private var width = widthDp * SCALE
    private var height = heightDp * SCALE
    private val executor = newMetalRenderExecutor("TaoMetalRender")
    private val renderDispatcher = executor.asCoroutineDispatcher()
    val view = PerfNative.view(widthDp, heightDp)
    private val layer = NativeMetalBridge.nativeAttach(view).also {
        NativeMetalBridge.nativeResize(it, width, height, SCALE.toFloat())
        StartTrace.mark("layer")
        NativeMetalBridge.nativeStartDisplayLink(it)
        StartTrace.mark("display link")
    }
    private val skia = onRenderThread {
        DirectContext.makeMetal(NativeMetalBridge.nativeDevicePtr(layer), NativeMetalBridge.nativeQueuePtr(layer))
            .apply { resourceCacheLimit = GPU_RESOURCE_CACHE_LIMIT_BYTES }
    }.also { StartTrace.mark("skia") }
    private val damage = MetalDrawableDamage()
    private val reclaimer = GpuCacheRestReclaimer {
        executor.submit { skia.purgeAtRest() }
        true
    }
    private val info = TaoWindowInfo().apply {
        containerSize = IntSize(width, height)
        containerDpSize = DpSize(widthDp.dp, heightDp.dp)
    }
    private val lifecycle = object : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
    }
    private val scope = CoroutineScope(context)
    private var linkStop: Job? = null
    private val frames = FrameDispatcher(scope) { frame() }
    private val bundle = canvasLayersSceneBundle(
        context,
        Density(SCALE.toFloat()),
        LayoutDirection.Ltr,
        IntSize(width, height),
        object : PlatformContext by PlatformContext.Empty() {
            override val windowInfo = info
        },
    ) { frames.scheduleFrame() }

    /** Frames that were presented, and the pixels they painted. */
    var frameCount = 0
        private set
    var paintedPixels = 0L
        private set
    var onPresent: () -> Unit = {}

    val skiaCacheBytes: Long get() = onRenderThread { PerfNative.skiaCacheBytes(getPtr(skia)) }

    fun setContent(content: @Composable () -> Unit) {
        bundle.scene.setContent { CompositionLocalProvider(LocalLifecycleOwner provides lifecycle, content = content) }
        frames.scheduleFrame()
    }

    /** As when a person drags an edge of the window. */
    fun resize(widthDp: Int, heightDp: Int) {
        width = widthDp * SCALE
        height = heightDp * SCALE
        PerfNative.resize(view, widthDp, heightDp)
        NativeMetalBridge.nativeResize(layer, width, height, SCALE.toFloat())
        info.containerSize = IntSize(width, height)
        info.containerDpSize = DpSize(widthDp.dp, heightDp.dp)
        bundle.scene.size = IntSize(width, height)
        frames.scheduleFrame()
    }

    fun scroll(x: Int, y: Int, lines: Float) {
        bundle.scene.sendPointerEvent(
            PointerEventType.Scroll,
            Offset(x * SCALE.toFloat(), y * SCALE.toFloat()),
            scrollDelta = Offset(0f, lines),
            timeMillis = System.nanoTime() / 1_000_000,
        )
    }

    /** In dp, like the pointer of a person. */
    fun pointer(type: PointerEventType, x: Float, y: Float, isPressed: Boolean) {
        bundle.scene.sendPointerEvent(
            type,
            Offset(x * SCALE, y * SCALE),
            timeMillis = System.nanoTime() / 1_000_000,
            buttons = PointerButtons(isPrimaryPressed = isPressed),
            button = if (type == PointerEventType.Move) null else PointerButton.Primary,
        )
    }

    private fun <T> onRenderThread(block: () -> T): T = executor.submit(Callable { block() }).get()

    private suspend fun frame() {
        reclaimer.onFrame()
        linkStop?.cancel()
        NativeMetalBridge.nativeStartDisplayLink(layer)
        var changed: IntRect? = null
        val picture = recordSceneToPicture(bundle, width, height) {
            changed = if (PartialRedraw.enabled) bundle.frameDamage(width, height) else null
        }
        withContext(renderDispatcher) {
            val isPresented = picture.use {
                damage.replay(layer, skia, it, BACKGROUND, width, height, changed, mustPresent = false) { layer, drawable ->
                    NativeMetalBridge.nativePresent(layer, drawable)
                }
            }
            if (isPresented) {
                frameCount++
                paintedPixels += damage.lastRepaint?.let { it.width.toLong() * it.height } ?: (width.toLong() * height)
                onPresent()
            }
        }
        withContext(Dispatchers.IO) { NativeMetalBridge.nativeVSyncWait(layer) }
        linkStop = scope.launch {
            delay(DISPLAY_LINK_IDLE_MILLIS)
            NativeMetalBridge.nativeStopDisplayLink(layer)
        }
    }

    private companion object {
        const val SCALE = 2
        const val DISPLAY_LINK_IDLE_MILLIS = 500L
        const val BACKGROUND = 0xFF111111.toInt()
    }
}
