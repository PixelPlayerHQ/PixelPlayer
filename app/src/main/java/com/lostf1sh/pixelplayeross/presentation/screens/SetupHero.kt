package com.lostf1sh.pixelplayeross.presentation.screens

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
import com.lostf1sh.pixelplayeross.data.worker.SyncProgress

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
 * One shape that morphs from wherever it is to each new target. Only [progress] changes while
 * a morph runs, and it is read in the draw phase, so a morph costs a redraw per frame and a
 * settled shape costs nothing.
 */
@Stable
private class HeroMorph(initial: RoundedPolygon) {
    private var from = initial
    private var to = initial
    var morph by mutableStateOf(Morph(initial, initial))
        private set
    /** Starts at 0 so the first shape grows in too. */
    val progress = Animatable(0f)

    suspend fun morphTo(target: RoundedPolygon, spec: AnimationSpec<Float>) {
        if (target !== to) {
            // Interrupted half way: carry on from whichever end it is closer to.
            from = if (progress.value < 0.5f) from else to
            to = target
            morph = Morph(from, target)
            progress.snapTo(0f)
        }
        progress.animateTo(1f, spec)
    }
}

/**
 * Backdrop for the first-run setup (after Flow's onboarding hero): every step has its own
 * MaterialShapes pair that morphs from the previous step's, growing from 86% and unwinding
 * 45° on the way. Petal changes on the library step use the quicker spec.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SetupHeroBackdrop(
    page: SetupPage,
    petalStage: Int,
    modifier: Modifier = Modifier,
) {
    val shapes = setupHeroShapes(page, petalStage)
    val primary = remember { HeroMorph(shapes.primary) }
    val secondary = remember { HeroMorph(shapes.secondary) }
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
                drawHeroShape(primary, androidPath, path, bigCenter, big, spin = -45f, primaryColor)
                drawHeroShape(secondary, androidPath, path, smallCenter, small, spin = 45f, secondaryColor)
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
    spin: Float,
    color: Color,
) {
    val p = hero.progress.value
    androidPath.rewind()
    hero.morph.toPath(p.coerceIn(0f, 1f), androidPath)
    val side = diameter * (0.86f + 0.14f * p)
    withTransform({
        translate(center.x, center.y)
        rotate(spin * (1f - p), pivot = Offset.Zero)
        scale(side, side, pivot = Offset.Zero)
        // MaterialShapes are normalised to the unit square around (0.5, 0.5).
        translate(-0.5f, -0.5f)
    }) {
        drawPath(path, color)
    }
}
