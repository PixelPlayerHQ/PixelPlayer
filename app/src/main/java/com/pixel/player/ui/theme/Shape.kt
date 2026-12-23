package com.pixel.player.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

// largeIncreased is raised with large: Material's default of 20.dp would make it the smaller one.
val Shapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    largeIncreased = RoundedCornerShape(28.dp)
)

/** Outer corner of a group of rows, such as a settings section. */
val SegmentedGroupCorner = 24.dp

/** Corner of a single row inside such a group. */
val SegmentedRowCorner = 10.dp

/** Space between the rows of a group. */
val SegmentedRowGap = 2.dp
