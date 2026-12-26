package com.pixel.player.pista

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.IconCompat
import com.pixel.player.MainActivity
import com.pixel.player.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/** A second icon for the home screen with a picture from the phone. */
internal object HomeIcon {
    private const val SIZE = 432

    /** The launcher may crop everything outside the middle 72 of an adaptive icon's 108 parts. */
    private const val ART = SIZE * 72 / 108

    /** Asks the home screen to add the icon; false when it cannot. */
    suspend fun add(context: Context, uri: Uri): Boolean {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
        val icon = try {
            withContext(Dispatchers.IO) { draw(decodeSampled(context, uri, maxSide = 1024)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Could not read the icon picture")
            return false
        }
        val name = context.getString(R.string.app_name)
        val shortcut = ShortcutInfoCompat.Builder(context, "home_icon_${System.currentTimeMillis()}")
            .setShortLabel(name)
            .setIcon(IconCompat.createWithAdaptiveBitmap(icon))
            .setIntent(
                Intent(context, MainActivity::class.java)
                    .setAction(Intent.ACTION_MAIN)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            )
            .build()
        return ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
    }

    private fun draw(picture: Bitmap): Bitmap {
        val icon = createBitmap(SIZE, SIZE)
        val side = minOf(picture.width, picture.height)
        val left = (picture.width - side) / 2
        val top = (picture.height - side) / 2
        val edge = (SIZE - ART) / 2
        Canvas(icon).apply {
            drawColor(Color.WHITE)
            drawBitmap(
                picture,
                Rect(left, top, left + side, top + side),
                Rect(edge, edge, SIZE - edge, SIZE - edge),
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
            )
        }
        return icon
    }
}
