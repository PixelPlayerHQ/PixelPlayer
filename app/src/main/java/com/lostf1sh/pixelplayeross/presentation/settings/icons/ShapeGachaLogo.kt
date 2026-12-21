package com.lostf1sh.pixelplayeross.presentation.settings.icons

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.presentation.utils.LocalAppHapticsConfig
import com.lostf1sh.pixelplayeross.presentation.utils.performAppCompatHapticFeedback
import kotlinx.coroutines.launch
import kotlin.random.Random

/** Shapes the About logo can land on; one is drawn each time the screen opens. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val GachaShapes by lazy {
    listOf(
        MaterialShapes.Cookie4Sided,
        MaterialShapes.Cookie6Sided,
        MaterialShapes.Cookie7Sided,
        MaterialShapes.Cookie9Sided,
        MaterialShapes.Cookie12Sided,
        MaterialShapes.Clover4Leaf,
        MaterialShapes.Clover8Leaf,
        MaterialShapes.SoftBurst,
    )
}

/** Container roles the logo can sit on: Fixed colours read the same in light and dark themes. */
private enum class GachaColor { PRIMARY, SECONDARY, TERTIARY }

/**
 * The app mark on a random MaterialShapes cookie or clover in a random Fixed colour (after
 * Read You's About page). Pressing it morphs the shape into a circle; releasing morphs it back,
 * with a light haptic tick on each. Drawn in the draw phase from one precomputed [Morph], so
 * the press animation never recomposes and nothing runs while it rests.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ShapeGachaLogo(
    modifier: Modifier = Modifier,
    onClickLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    // Saveable so a rotation or theme change keeps the roll; reopening the screen rerolls.
    val shapeIndex = rememberSaveable { Random.nextInt(GachaShapes.size) }
    val colorIndex = rememberSaveable { Random.nextInt(GachaColor.entries.size) }
    val morph = remember(shapeIndex) { Morph(GachaShapes[shapeIndex], MaterialShapes.Circle) }
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val currentOnClick by rememberUpdatedState(onClick)
    val clickable = onClick != null
    val view = LocalView.current
    val hapticsConfig = LocalAppHapticsConfig.current
    val pressSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val releaseSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()

    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (GachaColor.entries[colorIndex]) {
        GachaColor.PRIMARY -> scheme.primaryFixed to scheme.onPrimaryFixed
        GachaColor.SECONDARY -> scheme.secondaryFixed to scheme.onSecondaryFixed
        GachaColor.TERTIARY -> scheme.tertiaryFixed to scheme.onTertiaryFixed
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .pointerInput(clickable) {
                detectTapGestures(
                    onPress = {
                        performAppCompatHapticFeedback(view, hapticsConfig, HapticFeedbackConstantsCompat.VIRTUAL_KEY)
                        scope.launch { progress.animateTo(1f, pressSpec) }
                        // No release tick when the press turns into a scroll.
                        if (tryAwaitRelease()) {
                            performAppCompatHapticFeedback(view, hapticsConfig, HapticFeedbackConstantsCompat.VIRTUAL_KEY_RELEASE)
                        }
                        scope.launch { progress.animateTo(0f, releaseSpec) }
                    },
                    onTap = if (clickable) { _ -> currentOnClick?.invoke() } else null
                )
            }
            .then(
                if (clickable) {
                    Modifier.semantics {
                        role = Role.Button
                        onClick(label = onClickLabel) { currentOnClick?.invoke(); true }
                    }
                } else {
                    Modifier
                }
            )
            .drawWithCache {
                val androidPath = android.graphics.Path()
                val path = androidPath.asComposePath()
                val side = size.minDimension
                onDrawBehind {
                    val p = progress.value
                    androidPath.rewind()
                    morph.toPath(p.coerceIn(0f, 1f), androidPath)
                    // A quarter turn while pressing makes the cookie roll into the circle.
                    rotate(degrees = 90f * p, pivot = center) {
                        translate(center.x - side / 2f, center.y - side / 2f) {
                            scale(side, side, pivot = Offset.Zero) {
                                drawPath(path, container)
                            }
                        }
                    }
                }
            }
    ) {
        Icon(
            painter = painterResource(R.drawable.pixelplayer_base_monochrome),
            contentDescription = null,
            tint = content,
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        )
    }
}
