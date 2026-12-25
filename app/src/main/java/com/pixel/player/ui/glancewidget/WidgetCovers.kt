package com.pixel.player.ui.glancewidget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import com.pixel.player.utils.SharedWork
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.roundToInt
import timber.log.Timber

/** A cover a widget shows: [bytes] that came with the player state, or else read from the address [id]. */
internal class WidgetCover private constructor(val id: String, val bytes: ByteArray?) {
    companion object {
        fun of(bytes: ByteArray) = WidgetCover("bytes:${bytes.contentHashCode()}:${bytes.size}", bytes)

        fun at(uri: String) = WidgetCover(uri, bytes = null)
    }
}

/** A cover at the size a widget needs it in. */
internal class WidgetCoverRequest(
    val cover: WidgetCover,
    val widthPx: Int,
    val heightPx: Int,
    /** Above 0 where the bitmap itself has to be cut to shape. */
    val cornerRadiusPx: Int,
) {
    /** Names the bitmap: the same cover for a larger box is another one. */
    val key = "${cover.id}@${widthPx}x$heightPx/$cornerRadiusPx"
}

/**
 * Android 11 ignores Glance's `cornerRadius`, so there the bitmap is made for exactly this shape.
 * Later versions clip it, and boxes of similar size share a bitmap.
 */
internal fun widgetCoverRequest(
    cover: WidgetCover,
    shape: WidgetCoverShape,
    density: Float,
    clipsCorners: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
): WidgetCoverRequest {
    val widthPx = (shape.width.value * density).roundToInt().coerceAtLeast(1)
    val heightPx = (shape.height.value * density).roundToInt().coerceAtLeast(1)
    if (!clipsCorners) {
        return WidgetCoverRequest(cover, widthPx, heightPx, (shape.cornerRadius.value * density).roundToInt())
    }
    var edge = SMALLEST_EDGE_PX
    while (edge < max(widthPx, heightPx)) edge *= 2
    return WidgetCoverRequest(cover, edge, edge, cornerRadiusPx = 0)
}

private const val SMALLEST_EDGE_PX = 64

/** Loads widget covers off the main thread, where Glance composes the widgets. */
internal object WidgetCovers {
    private const val FAILURE_RETRY_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loads = SharedWork<String, Bitmap?>(scope)
    private val failedAt = ConcurrentHashMap<String, Long>()

    fun cached(request: WidgetCoverRequest): Bitmap? = AlbumArtBitmapCache.getBitmap(request.key)

    /** Null when the song has no cover, or it could not be read. */
    suspend fun load(context: Context, request: WidgetCoverRequest): Bitmap? {
        cached(request)?.let { return it }
        val now = SystemClock.elapsedRealtime()
        if (failedAt[request.key]?.let { now - it < FAILURE_RETRY_MS } == true) return null
        val appContext = context.applicationContext
        return loads.await(request.key) {
            val bitmap = try {
                decode(appContext, request)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Timber.tag("WidgetCovers").w(e, "Could not load a widget cover")
                null
            }
            if (bitmap != null) {
                failedAt.remove(request.key)
                AlbumArtBitmapCache.putBitmap(request.key, bitmap)
            } else {
                failedAt.values.removeAll { now - it >= FAILURE_RETRY_MS }
                failedAt[request.key] = SystemClock.elapsedRealtime()
            }
            bitmap
        }
    }

    /** Loads a cover for a widget that will be drawn soon, whether or not the caller waits for it. */
    fun preload(context: Context, request: WidgetCoverRequest): Job = scope.launch { load(context, request) }

    private suspend fun decode(context: Context, request: WidgetCoverRequest): Bitmap? {
        val bytes = request.cover.bytes
        val uri = request.cover.id
        val bitmap = when {
            bytes != null -> decodeSampledBitmap(bytes, request.widthPx, request.heightPx)
            isLocalWidgetArtwork(uri) ->
                decodeWidgetAlbumArtBitmap(context, uri, request.widthPx, request.heightPx)
            else -> loadServerCover(context, request)
        } ?: return null
        return if (request.cornerRadiusPx > 0) bitmap.cutTo(request) else bitmap
    }

    /** Navidrome, Jellyfin and web covers, from the caches of the app's image loader if they are there. */
    private suspend fun loadServerCover(context: Context, request: WidgetCoverRequest): Bitmap? =
        context.imageLoader.execute(
            ImageRequest.Builder(context)
                .data(request.cover.id.toUri())
                .size(request.widthPx, request.heightPx)
                .scale(Scale.FILL)
                .precision(Precision.EXACT)
                .allowHardware(false)
                .memoryCachePolicy(CachePolicy.READ_ONLY)
                .build()
        ).drawable?.toBitmap()

    private fun Bitmap.cutTo(request: WidgetCoverRequest): Bitmap {
        val boxWidth = request.widthPx.toFloat()
        val boxHeight = request.heightPx.toFloat()
        val scale = max(boxWidth / width, boxHeight / height)
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate((boxWidth - width * scale) / 2f, (boxHeight - height * scale) / 2f)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(this@cutTo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                .apply { setLocalMatrix(matrix) }
        }
        val radius = request.cornerRadiusPx.toFloat()
        return createBitmap(request.widthPx, request.heightPx).also {
            Canvas(it).drawRoundRect(0f, 0f, boxWidth, boxHeight, radius, radius, paint)
        }
    }
}
