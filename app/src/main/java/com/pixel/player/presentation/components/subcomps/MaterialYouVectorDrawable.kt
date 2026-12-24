package com.pixel.player.presentation.components.subcomps

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.ContextThemeWrapper
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asAndroidColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.pixel.player.R
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import kotlin.math.roundToInt

/**
 * Inflates an XML vector that depends on Android theme attrs using the app's
 * actual light/dark mode, not that of the underlying Activity.
 */
@Composable
fun MaterialYouVectorDrawable(
    modifier: Modifier = Modifier,
    @DrawableRes drawableResId: Int,
    contentScale: ContentScale = ContentScale.Fit
) {
    val context = LocalContext.current
    val isDarkTheme = LocalPixelPlayerDarkTheme.current
    val themedContext = remember(context, isDarkTheme) {
        context.createVectorThemedContext(isDarkTheme = isDarkTheme)
    }
    val drawable = remember(themedContext, drawableResId) {
        AppCompatResources.getDrawable(themedContext, drawableResId)?.mutate()
    }

    drawable?.let {
        val painter = remember(it) { StaticDrawablePainter(it) }
        Image(
            painter = painter,
            contentDescription = null,
            contentScale = contentScale,
            modifier = modifier
        )
    }
}

private class StaticDrawablePainter(
    private val drawable: Drawable
) : Painter() {

    override val intrinsicSize: Size
        get() = if (drawable.intrinsicWidth >= 0 && drawable.intrinsicHeight >= 0) {
            Size(drawable.intrinsicWidth.toFloat(), drawable.intrinsicHeight.toFloat())
        } else {
            Size.Unspecified
        }

    override fun applyAlpha(alpha: Float): Boolean {
        drawable.alpha = (alpha * 255f).roundToInt().coerceIn(0, 255)
        return true
    }

    override fun applyColorFilter(colorFilter: ColorFilter?): Boolean {
        drawable.colorFilter = colorFilter?.asAndroidColorFilter()
        return true
    }

    override fun DrawScope.onDraw() {
        drawIntoCanvas { canvas ->
            drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
            drawable.draw(canvas.nativeCanvas)
        }
    }
}

private fun Context.createVectorThemedContext(isDarkTheme: Boolean): Context {
    val themedConfiguration = Configuration(resources.configuration).apply {
        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
            if (isDarkTheme) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
    }
    val modeContext = createConfigurationContext(themedConfiguration)
    return ContextThemeWrapper(modeContext, R.style.Theme_PixelPlayer).apply {
        // Without dynamic color, PixelPlayerTheme uses the app's own palette instead of Material's.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            theme.applyStyle(R.style.ThemeOverlay_PixelPlayer_StaticBackground, true)
        }
    }
}
