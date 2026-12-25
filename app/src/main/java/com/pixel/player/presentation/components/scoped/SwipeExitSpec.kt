package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring

/** Finishes a swipe that removes something, in px. It goes on at the speed the finger let go with. */
internal val SwipeExitSpec: AnimationSpec<Float> =
    spring(stiffness = Spring.StiffnessMedium, visibilityThreshold = 1f)
