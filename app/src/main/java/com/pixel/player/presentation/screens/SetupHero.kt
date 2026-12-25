package com.pixel.player.presentation.screens

import android.graphics.Matrix
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.toPath
import androidx.graphics.shapes.transformed
import com.pixel.player.data.worker.SyncProgress
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Shapes a setup step's backdrop settles on: a large one top-end, a smaller one bottom-start. */
private class SetupHeroShapes(val primary: RoundedPolygon, val secondary: RoundedPolygon)

/**
 * The backdrop's shapes for [page]. The library step uses [petalStage] (see [setupPetalStage]):
 * its clover gains petals as the library scan advances.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun setupHeroShapes(page: SetupPage, petalStage: Int): SetupHeroShapes = with(MaterialShapes) {
    when (page) {
        SetupPage.Welcome -> SetupHeroShapes(SoftBurst, Cookie4Sided)
        SetupPage.MediaPermission -> SetupHeroShapes(Cookie9Sided, Clover4Leaf)
        SetupPage.NotificationsPermission -> SetupHeroShapes(Cookie6Sided, Pentagon)
        SetupPage.BackupRestore -> SetupHeroShapes(Cookie4Sided, Cookie6Sided)
        SetupPage.DirectorySelection -> SetupHeroShapes(
            primary = when (petalStage) {
                0 -> Clover4Leaf
                1 -> Clover8Leaf
                else -> Flower
            },
            secondary = Cookie9Sided
        )
        SetupPage.ExternalServices -> SetupHeroShapes(Sunny, Clover8Leaf)
        SetupPage.ThemeSelection -> SetupHeroShapes(Cookie12Sided, Arch)
        SetupPage.LibraryLayout -> SetupHeroShapes(Gem, Cookie7Sided)
        SetupPage.NavBarLayout -> SetupHeroShapes(Puffy, Sunny)
        SetupPage.AlarmsPermission -> SetupHeroShapes(Cookie7Sided, Cookie12Sided)
        SetupPage.BatteryOptimization -> SetupHeroShapes(VerySunny, Puffy)
        SetupPage.Finish -> SetupHeroShapes(SoftBoom, Flower)
    }
}

/**
 * How many petals the library step shows: 0 before or without a scan, 1 once a running scan
 * is halfway, 2 when it has finished.
 */
internal fun setupPetalStage(progress: SyncProgress): Int = when {
    progress.isCompleted -> 2
    progress.isRunning && progress.progress >= 0.5f -> 1
    else -> 0
}

/**
 * One shape that morphs from wherever it is to each new target, turning by [turn] degrees on the
 * way. Only the animated values change while a morph runs, and they are read in the draw phase, so
 * a morph costs a redraw per frame and a settled shape costs nothing.
 *
 * The turn adds up over the steps, so the angle never has to jump back; each target is turned the
 * other way first and still comes to rest upright.
 */
@Stable
private class HeroMorph(initial: RoundedPolygon, private val turn: Float) {
    private var target = initial
    private var from = initial
    private var to = initial
    private var restAngle = 0f
    var morph by mutableStateOf(Morph(initial, initial))
        private set
    val progress = Animatable(0f)
    /** Both start away from their resting value, so the first shape grows and turns into place. */
    val angle = Animatable(-turn)
    val scale = Animatable(0.86f)

    suspend fun morphTo(shape: RoundedPolygon, spec: AnimationSpec<Float>) = coroutineScope {
        if (shape !== target) {
            target = shape
            restAngle += turn
            // Interrupted half way: carry on from whichever end it is closer to.
            from = if (progress.value < 0.5f) from else to
            to = shape.rotated(-restAngle)
            morph = Morph(from, to)
            progress.snapTo(0f)
        }
        launch { angle.animateTo(restAngle, spec) }
        launch { scale.animateTo(1f, spec) }
        progress.animateTo(1f, spec)
    }
}

/** MaterialShapes are normalised to the unit square, so they turn around (0.5, 0.5). */
private fun RoundedPolygon.rotated(degrees: Float): RoundedPolygon =
    transformed(Matrix().apply { setRotate(degrees, 0.5f, 0.5f) })

/**
 * Backdrop for the first-run setup (after Flow's onboarding hero): every step has its own
 * MaterialShapes pair that morphs from the previous step's, turning 45° on the way. The first
 * pair also grows in from 86%. Petal changes on the library step use the quicker spec.
 */
@Composable
internal fun SetupHeroBackdrop(
    page: SetupPage,
    petalStage: Int,
    modifier: Modifier = Modifier,
) {
    val shapes = setupHeroShapes(page, petalStage)
    val primary = remember { HeroMorph(shapes.primary, turn = 45f) }
    val secondary = remember { HeroMorph(shapes.secondary, turn = -45f) }
    val slowSpec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val fastSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    // Petal changes keep the page; only those take the quick spec.
    val lastPage = remember { arrayOf<SetupPage?>(null) }

    LaunchedEffect(shapes.primary) {
        val spec = if (lastPage[0] == page) fastSpec else slowSpec
        lastPage[0] = page
        primary.morphTo(shapes.primary, spec)
    }
    LaunchedEffect(shapes.secondary) {
        secondary.morphTo(shapes.secondary, slowSpec)
    }

    val primaryColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    val secondaryColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)

    Box(
        modifier = modifier.drawWithCache {
            val androidPath = android.graphics.Path()
            val path = androidPath.asComposePath()
            val big = size.minDimension * 0.9f
            val small = size.minDimension * 0.6f
            // Far enough in that a step's shape (and the library step's petals) reads as a shape.
            val bigCenter = Offset(size.width * 0.86f, size.height * 0.07f)
            // Low enough to clear the page content's own backgrounds; the bottom bar covers the rest.
            val smallCenter = Offset(0f, size.height * 0.86f)
            onDrawBehind {
                drawHeroShape(primary, androidPath, path, bigCenter, big, primaryColor)
                drawHeroShape(secondary, androidPath, path, smallCenter, small, secondaryColor)
            }
        }
    )
}

private fun DrawScope.drawHeroShape(
    hero: HeroMorph,
    androidPath: android.graphics.Path,
    path: Path,
    center: Offset,
    diameter: Float,
    color: Color,
) {
    androidPath.rewind()
    hero.morph.toPath(hero.progress.value.coerceIn(0f, 1f), androidPath)
    val side = diameter * hero.scale.value
    withTransform({
        translate(center.x, center.y)
        rotate(hero.angle.value, pivot = Offset.Zero)
        scale(side, side, pivot = Offset.Zero)
        translate(-0.5f, -0.5f)
    }) {
        drawPath(path, color)
    }
}
