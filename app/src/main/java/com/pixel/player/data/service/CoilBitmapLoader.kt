package com.pixel.player.data.service

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.pixel.player.pista.PistaSettings
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class CoilBitmapLoader(private val context: Context, private val scope: CoroutineScope) : BitmapLoader {

    companion object {
        // Keep platform MediaSession / Bluetooth AVRCP bitmaps bounded (~1 MB ARGB_8888 max,
        // ~576 KB on low-RAM devices) so track transitions do not push oversized bitmaps over Binder/AVRCP.
        private const val MAX_NOTIFICATION_ARTWORK_SIZE_PX = 512
        private const val LOW_RAM_NOTIFICATION_ARTWORK_SIZE_PX = 384
    }

    private val maxNotificationArtworkSizePx: Int by lazy {
        val isLowRam = context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == true
        if (isLowRam) LOW_RAM_NOTIFICATION_ARTWORK_SIZE_PX else MAX_NOTIFICATION_ARTWORK_SIZE_PX
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
        return loadBitmapInternal(uri)
    }

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
        return loadBitmapInternal(data)
    }

    private fun loadBitmapInternal(data: Any): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()

        scope.launch(Dispatchers.Default) {
            try {
                if (!PistaSettings.get(context).controls.value.showCover) {
                    future.set(createBitmap(64, 64).apply { eraseColor(0xFF0E1016.toInt()) })
                    return@launch
                }
                val targetPx = maxNotificationArtworkSizePx
                val request = ImageRequest.Builder(context)
                    .data(data)
                    .size(targetPx, targetPx)
                    .precision(Precision.INEXACT)
                    .allowHardware(false)
                    .memoryCachePolicy(CachePolicy.READ_ONLY)
                    .build()
                
                val result = context.imageLoader.execute(request)
                val drawable = result.drawable
                
                if (drawable != null) {
                    val bitmap = (drawable as? BitmapDrawable)?.bitmap?.takeIf { !it.isRecycled }
                        ?: drawable.toBitmap()
                    future.set(bitmap)
                } else {
                    future.setException(IllegalStateException("Coil returned null drawable for data: $data"))
                }
            } catch (e: Exception) {
                future.setException(e)
            }
        }
        return future
    }

    override fun supportsMimeType(mimeType: String): Boolean {
        return true
    }
}
