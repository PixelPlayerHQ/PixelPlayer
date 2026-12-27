package com.pixel.player.presentation.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.pixel.player.data.preferences.ExpressiveNavBarPreferences
import com.pixel.player.data.preferences.NavBarStyle
import kotlinx.coroutines.flow.collectLatest

private val CollapseAfterScroll = 56.dp
private val ExpandAfterScroll = 32.dp

internal enum class NavBarCollapseMode {
    Never,
    OnScroll,
    Always;

    companion object {
        fun of(navBarStyle: String, preferences: ExpressiveNavBarPreferences): NavBarCollapseMode = when {
            navBarStyle != NavBarStyle.EXPRESSIVE -> Never
            preferences.alwaysCollapsed -> Always
            preferences.collapseOnScroll -> OnScroll
            else -> Never
        }
    }
}

/**
 * Decides when the bar is collapsed.
 *
 * With [NavBarCollapseMode.OnScroll] scrolling down collapses it, and scrolling up, a tap or another
 * tab opens it. With [NavBarCollapseMode.Always] only a tap opens it, until the next scroll or the
 * choice of a tab.
 */
@Stable
internal class NavBarCollapseState(
    private val mode: NavBarCollapseMode,
    private val collapseAfterPx: Float,
    private val expandAfterPx: Float
) {
    private val restsCollapsed = mode == NavBarCollapseMode.Always

    var isCollapsed by mutableStateOf(restsCollapsed)
        private set

    /** Distance scrolled in the current direction, negative while the page moves up. */
    private var travel = 0f
    private var ignoresFling = false
    private var shownTab: String? = null

    /** @param deltaY how far the page moved, negative when scrolling down. */
    fun onScroll(deltaY: Float, isFling: Boolean) {
        if (mode == NavBarCollapseMode.Never || deltaY == 0f) return
        if (!isFling) ignoresFling = false
        if (ignoresFling) return

        val distance = if (travel * deltaY < 0f) deltaY else travel + deltaY
        travel = distance.coerceIn(-collapseAfterPx, expandAfterPx)
        if (travel <= -collapseAfterPx) {
            isCollapsed = true
        } else if (travel >= expandAfterPx) {
            isCollapsed = restsCollapsed
        }
    }

    fun expand() = settle(collapsed = false)

    fun onTabPicked() = settle(collapsed = restsCollapsed)

    /** Coming back to the tab that was left keeps the bar as it was. */
    fun onTabShown(route: String) {
        if (route == shownTab) return
        shownTab = route
        settle(collapsed = restsCollapsed)
    }

    private fun settle(collapsed: Boolean) {
        isCollapsed = collapsed
        travel = 0f
        // A list that still runs from an earlier fling must not undo a tap.
        ignoresFling = true
    }
}

/** The expressive bar's way between open and collapsed. It stays open for every other style. */
@Stable
internal class NavBarDock(
    private val mode: NavBarCollapseMode,
    val collapse: NavBarCollapseState,
    private val animation: Animatable<Float, AnimationVector1D>
) {
    /** 0 open, 1 collapsed, and a little beyond either while the spring settles. */
    val progress: Float get() = animation.value

    suspend fun follow(animationSpec: FiniteAnimationSpec<Float>) {
        if (mode == NavBarCollapseMode.Never) {
            if (animation.value != 0f) animation.animateTo(0f, animationSpec)
            return
        }
        snapshotFlow { collapse.isCollapsed }.collectLatest { collapsed ->
            animation.animateTo(if (collapsed) 1f else 0f, animationSpec)
        }
    }

    /** Null when scrolling never collapses the bar. */
    fun scrollConnection(isBarShown: () -> Boolean): NestedScrollConnection? {
        if (mode == NavBarCollapseMode.Never) return null
        return object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (isBarShown()) {
                    collapse.onScroll(consumed.y, isFling = source != NestedScrollSource.UserInput)
                }
                return Offset.Zero
            }
        }
    }
}

/**
 * @param animatesModeChanges off for the app's bar, which only learns its mode once the settings are
 * read and must not move then.
 */
@Composable
internal fun rememberNavBarDock(mode: NavBarCollapseMode, animatesModeChanges: Boolean = false): NavBarDock {
    val density = LocalDensity.current
    val animation = remember(if (animatesModeChanges) null else mode) {
        Animatable(if (mode == NavBarCollapseMode.Always) 1f else 0f)
    }
    val dock = remember(mode, density, animation) {
        with(density) {
            NavBarDock(
                mode = mode,
                collapse = NavBarCollapseState(mode, CollapseAfterScroll.toPx(), ExpandAfterScroll.toPx()),
                animation = animation
            )
        }
    }
    val spec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    LaunchedEffect(dock, spec) { dock.follow(spec.settlingWithin(0.001f)) }
    return dock
}

/** A spring stops within 0.01 of its target by default, a visible jump when 1 is most of the screen. */
internal fun FiniteAnimationSpec<Float>.settlingWithin(threshold: Float): FiniteAnimationSpec<Float> =
    if (this is SpringSpec<Float>) spring(dampingRatio, stiffness, threshold) else this

/**
 * Lays out the expressive bar in the width it is given: from edge to edge while open, a pill at the
 * start while collapsed. The space it reports does not change, so nothing around it is measured again.
 */
internal fun Modifier.expressiveNavBarBounds(dock: NavBarDock): Modifier = layout { measurable, constraints ->
    val progress = dock.progress
    val sideGap = ExpressiveNavBarSideGap.roundToPx()
    val openHeight = ExpressiveNavBarHeight.roundToPx()
    val width = lerp(constraints.maxWidth - sideGap * 2, ExpressiveNavBarDockedWidth.roundToPx(), progress)
        .coerceAtLeast(0)
    val height = lerp(openHeight, ExpressiveNavBarDockedHeight.roundToPx(), progress).coerceAtLeast(0)
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(constraints.maxWidth, openHeight) {
        placeable.placeRelative(sideGap, openHeight - height)
    }
}
