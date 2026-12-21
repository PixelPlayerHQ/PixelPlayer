package com.lostf1sh.pixelplayeross.utils

import android.app.Activity
import androidx.core.graphics.createBitmap
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Environment
import android.os.Parcelable
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.annotation.DrawableRes
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.lostf1sh.pixelplayeross.R
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize

const val DEFAULT_ICON_EXPORT_SIZE_PX = 1024
const val DEFAULT_ICON_INSET_FRACTION = 0.19f
const val ROUNDED_ICON_CORNER_FRACTION = 0.24f
const val ICON_EXPORT_GALLERY_SUBFOLDER = "PixelPlayer"
private const val ICON_EXPORT_CACHE_DIRECTORY = "icon_export"
internal const val SHARE_CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L
internal const val SHARE_CACHE_MAX_FILES = 10

enum class IconExportShape(val fileSlug: String) {
    SQUARE("square"),
    ROUNDED("rounded"),
    CIRCLE("circle"),
}

enum class IconExportPalette(val fileSlug: String) {
    PRIMARY_CONTAINER("primary_container"),
    PRIMARY("primary"),
    SECONDARY_CONTAINER("secondary"),
    TERTIARY_CONTAINER("tertiary"),
    MONOCHROME_SURFACE("surface"),
}

data class IconColorPair(
    val background: Color,
    val foreground: Color,
)

data class GlyphBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

@Parcelize
data class IconExportSpec(
    val sizePx: Int = DEFAULT_ICON_EXPORT_SIZE_PX,
    val shape: IconExportShape = IconExportShape.SQUARE,
    val backgroundArgb: Int,
    val foregroundArgb: Int,
    val insetFraction: Float = DEFAULT_ICON_INSET_FRACTION,
) : Parcelable

/**
 * Opaque background and foreground colors of [palette] in [colorScheme]. Translucent roles (custom
 * themes can have them) are composited over [ColorScheme.surface], so the exported PNG looks the
 * same on any wallpaper.
 */
fun resolveIconColors(
    colorScheme: ColorScheme,
    palette: IconExportPalette,
): IconColorPair {
    val (rawBackground, rawForeground) = when (palette) {
        IconExportPalette.PRIMARY_CONTAINER ->
            colorScheme.primaryContainer to colorScheme.onPrimaryContainer
        IconExportPalette.PRIMARY ->
            colorScheme.primary to colorScheme.onPrimary
        IconExportPalette.SECONDARY_CONTAINER ->
            colorScheme.secondaryContainer to colorScheme.onSecondaryContainer
        IconExportPalette.TERTIARY_CONTAINER ->
            colorScheme.tertiaryContainer to colorScheme.onTertiaryContainer
        IconExportPalette.MONOCHROME_SURFACE ->
            colorScheme.surfaceContainerHighest to colorScheme.primary
    }

    val background = if (rawBackground.alpha < 1f) {
        rawBackground.compositeOver(colorScheme.surface.copy(alpha = 1f))
    } else {
        rawBackground
    }
    val foreground = if (rawForeground.alpha < 1f) rawForeground.compositeOver(background) else rawForeground
    return IconColorPair(background = background, foreground = foreground)
}

/** Centered bounds of the glyph inside a [sizePx] square, [insetFraction] of the side from each edge. */
fun calculateGlyphBounds(
    sizePx: Int,
    insetFraction: Float = DEFAULT_ICON_INSET_FRACTION,
): GlyphBounds {
    require(sizePx > 0) { "Icon export size must be positive: $sizePx" }
    val clampedInset = insetFraction.coerceIn(0f, 0.45f)
    val insetPx = (sizePx * clampedInset).roundToInt().coerceIn(0, (sizePx - 1) / 2)
    return GlyphBounds(
        left = insetPx,
        top = insetPx,
        right = sizePx - insetPx,
        bottom = sizePx - insetPx,
    )
}

/** The corner radius of [shape] for a [sizePx] square, in pixels. */
fun calculateCornerRadiusPx(
    sizePx: Int,
    shape: IconExportShape,
): Float {
    require(sizePx > 0) { "Icon export size must be positive: $sizePx" }
    return sizePx * cornerFraction(shape)
}

/** The corner radius of [shape] as a fraction of the icon side. */
fun cornerFraction(shape: IconExportShape): Float = when (shape) {
    IconExportShape.SQUARE -> 0f
    IconExportShape.ROUNDED -> ROUNDED_ICON_CORNER_FRACTION
    IconExportShape.CIRCLE -> 0.5f
}

/** A filesystem-safe PNG file name for an exported icon. */
fun buildIconExportFileName(
    shape: IconExportShape,
    palette: IconExportPalette,
    timestampMs: Long = System.currentTimeMillis(),
): String {
    val formatter = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    val stamp = formatter.format(Date(timestampMs))
    return "pixelplayer_icon_${palette.fileSlug}_${shape.fileSlug}_$stamp.png"
}

/**
 * Renders the themed app icon into an ARGB_8888 [Bitmap] of [IconExportSpec.sizePx]. The caller
 * recycles the bitmap.
 */
fun renderMaterial3IconBitmap(
    context: Context,
    spec: IconExportSpec,
    @DrawableRes drawableRes: Int = R.drawable.pixelplayer_base_monochrome,
): Bitmap {
    require(spec.sizePx > 0) { "Icon export size must be positive: ${spec.sizePx}" }

    val glyph = ContextCompat.getDrawable(context, drawableRes)?.mutate()
        ?: throw IOException("Unable to load app icon drawable")

    val bitmap = createBitmap(spec.sizePx, spec.sizePx)
    try {
        val canvas = Canvas(bitmap)
        val sizeF = spec.sizePx.toFloat()
        val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = spec.backgroundArgb
        }
        val radius = calculateCornerRadiusPx(spec.sizePx, spec.shape)
        canvas.drawRoundRect(0f, 0f, sizeF, sizeF, radius, radius, backgroundPaint)

        glyph.setTintMode(PorterDuff.Mode.SRC_IN)
        glyph.setTint(spec.foregroundArgb)
        val bounds = calculateGlyphBounds(spec.sizePx, spec.insetFraction)
        glyph.setBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)
        glyph.draw(canvas)

        return bitmap
    } catch (t: Throwable) {
        bitmap.recycle()
        throw t
    }
}

/** Renders the icon and writes it as PNG to the stream [openOutput] opens once the bitmap is ready. */
private fun writeIconPng(context: Context, spec: IconExportSpec, openOutput: () -> OutputStream) {
    val bitmap = renderMaterial3IconBitmap(context, spec)
    try {
        openOutput().use { stream ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) { "PNG encoding failed" }
        }
    } finally {
        bitmap.recycle()
    }
}

/**
 * Saves the icon PNG to Pictures/[ICON_EXPORT_GALLERY_SUBFOLDER] through MediaStore; inserting
 * app-owned media needs no storage permission on the supported Android versions.
 */
suspend fun saveMaterial3IconToGallery(
    context: Context,
    spec: IconExportSpec,
    fileName: String,
): Result<Uri> = withContext(Dispatchers.IO) {
    runCatching {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ICON_EXPORT_GALLERY_SUBFOLDER")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val itemUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Unable to create image entry in gallery")

        try {
            writeIconPng(context, spec) {
                resolver.openOutputStream(itemUri) ?: throw IOException("Unable to open gallery output stream")
            }
            resolver.update(itemUri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            itemUri
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw t
        }
    }
}

/**
 * Saves the icon PNG to [uri], a document the user just created. On failure the document is
 * removed, so no empty or partial file is left behind.
 */
suspend fun saveMaterial3IconToUri(
    context: Context,
    uri: Uri,
    spec: IconExportSpec,
): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        try {
            writeIconPng(context, spec) {
                context.contentResolver.openOutputStream(uri) ?: throw IOException("Unable to open selected file")
            }
        } catch (t: Throwable) {
            deleteDocumentQuietly(context, uri)
            throw t
        }
    }
}

/** Best-effort deletion of a just-created SAF document or content [uri] after a failed write. */
internal fun deleteDocumentQuietly(
    context: Context,
    uri: Uri,
) {
    val resolver = context.contentResolver
    val deletedViaDocuments = runCatching {
        DocumentsContract.isDocumentUri(context, uri) && DocumentsContract.deleteDocument(resolver, uri)
    }.getOrDefault(false)
    if (!deletedViaDocuments) {
        runCatching { resolver.delete(uri, null, null) }
    }
}

/**
 * A unique file name for a shared icon, so a new share never overwrites a file a receiving app
 * may still be reading.
 */
internal fun buildShareIconFileName(
    timestampMs: Long = System.currentTimeMillis(),
    uniqueToken: String = UUID.randomUUID().toString().replace("-", "").take(12),
): String {
    val sanitizedToken = uniqueToken
        .lowercase(Locale.US)
        .filter { it in 'a'..'z' || it in '0'..'9' }
        .ifEmpty { "0" }
    return "pixelplayer_m3_icon_${timestampMs}_$sanitizedToken.png"
}

/** Deletes expired or excess shared icons in [directory], never [excludeFile]. */
internal fun pruneExpiredShareCacheFiles(
    directory: File,
    nowMs: Long = System.currentTimeMillis(),
    maxAgeMs: Long = SHARE_CACHE_MAX_AGE_MS,
    maxRetainedFiles: Int = SHARE_CACHE_MAX_FILES,
    excludeFile: File? = null,
) {
    val files = directory.listFiles()?.filter { it.isFile } ?: return
    val excludedPath = excludeFile?.absolutePath
    val (expired, kept) = files
        .filter { it.absolutePath != excludedPath }
        .partition { nowMs - it.lastModified() >= maxAgeMs }
    expired.forEach { it.delete() }

    val allowedOtherFiles = (maxRetainedFiles - if (excludeFile != null) 1 else 0).coerceAtLeast(0)
    kept.sortedBy { it.lastModified() }
        .dropLast(allowedOtherFiles)
        .forEach { it.delete() }
}

/** Renders the icon to a fresh cache file, prunes older ones and opens the share sheet. */
suspend fun shareMaterial3Icon(
    context: Context,
    spec: IconExportSpec,
    chooserTitle: String,
): Result<Unit> {
    val shared = withContext(Dispatchers.IO) {
        runCatching {
            val directory = File(context.cacheDir, ICON_EXPORT_CACHE_DIRECTORY).apply { mkdirs() }
            val shareFile = File(directory, buildShareIconFileName())
            try {
                writeIconPng(context, spec) { shareFile.outputStream() }
            } catch (t: Throwable) {
                shareFile.delete()
                throw t
            }
            pruneExpiredShareCacheFiles(directory = directory, excludeFile = shareFile)
            shareFile to FileProvider.getUriForFile(context, "${context.packageName}.provider", shareFile)
        }
    }
    return shared.mapCatching { (file, uri) ->
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri(null, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, chooserTitle)
        if (context !is Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(chooser)
        } catch (t: Throwable) {
            file.delete()
            throw t
        }
    }
}
