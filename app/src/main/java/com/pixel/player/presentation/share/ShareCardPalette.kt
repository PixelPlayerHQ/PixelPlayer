package com.pixel.player.presentation.share

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.pixel.player.presentation.viewmodel.ColorSchemePair
import com.pixel.player.ui.theme.extractSeedColor
import com.pixel.player.ui.theme.generateColorSchemeFromSeed
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Cover sized for a 1080 px wide card. */
private const val ARTWORK_SIZE_PX = 1080

/** The cover drawn on the card and the palette taken from it. */
@Immutable
internal class ShareCardArtwork(val image: ImageBitmap?, val schemes: ColorSchemePair)

/**
 * Loads the cover and builds light and dark palettes from it. Without a cover the palette comes
 * from a hue derived from [fallbackKey], so the same song always gets the same colors.
 */
internal suspend fun loadShareCardArtwork(
    context: Context,
    artworkUri: String?,
    fallbackKey: String,
): ShareCardArtwork {
    val bitmap = artworkUri?.let { loadArtworkBitmap(context, it) }
    return withContext(Dispatchers.Default) {
        val seed = bitmap?.let { extractSeedColor(it) } ?: fallbackSeedColor(fallbackKey)
        ShareCardArtwork(image = bitmap?.asImageBitmap(), schemes = generateColorSchemeFromSeed(seed))
    }
}

private suspend fun loadArtworkBitmap(context: Context, uri: String): Bitmap? = try {
    val request = ImageRequest.Builder(context)
        .data(uri)
        .size(ARTWORK_SIZE_PX)
        // Seed extraction reads pixels, which hardware bitmaps do not allow.
        .allowHardware(false)
        // RGB_565 bands soft gradients and turns near-black covers green.
        .allowRgb565(false)
        .build()
    (context.imageLoader.execute(request) as? SuccessResult)?.drawable?.toBitmap()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Timber.w(e, "Share card artwork failed to load")
    null
}

internal fun fallbackSeedColor(key: String): Color =
    Color.hsv(hue = key.hashCode().mod(360).toFloat(), saturation = 0.5f, value = 0.75f)

/** The colors one card draws with, resolved from the palette, tone and accent variant. */
@Immutable
internal data class ShareCardColors(
    val background: Color,
    val surface: Color,
    val content: Color,
    val contentMuted: Color,
    val accent: Color,
    val onAccent: Color,
    val accentContainer: Color,
    val onAccentContainer: Color,
    /** Paper for the polaroid and receipt, near white or near black. */
    val paper: Color,
    val onPaper: Color,
    val isDark: Boolean,
)

internal fun shareCardColors(schemes: ColorSchemePair, tone: ShareCardTone, accentVariant: Int): ShareCardColors {
    val isDark = tone == ShareCardTone.DARK
    val scheme: ColorScheme = if (isDark) schemes.dark else schemes.light
    val accent: Color
    val onAccent: Color
    val container: Color
    val onContainer: Color
    when (accentVariant.mod(SHARE_CARD_ACCENT_VARIANTS)) {
        0 -> {
            accent = scheme.primary; onAccent = scheme.onPrimary
            container = scheme.primaryContainer; onContainer = scheme.onPrimaryContainer
        }
        1 -> {
            accent = scheme.secondary; onAccent = scheme.onSecondary
            container = scheme.secondaryContainer; onContainer = scheme.onSecondaryContainer
        }
        else -> {
            accent = scheme.tertiary; onAccent = scheme.onTertiary
            container = scheme.tertiaryContainer; onContainer = scheme.onTertiaryContainer
        }
    }
    return ShareCardColors(
        background = scheme.surface,
        surface = scheme.surfaceContainerHighest,
        content = scheme.onSurface,
        contentMuted = scheme.onSurfaceVariant,
        accent = accent,
        onAccent = onAccent,
        accentContainer = container,
        onAccentContainer = onContainer,
        paper = if (isDark) Color(0xFF1F1F22) else Color(0xFFFBF8F2),
        onPaper = if (isDark) Color(0xFFEDEAE4) else Color(0xFF1C1B1A),
        isDark = isDark,
    )
}
