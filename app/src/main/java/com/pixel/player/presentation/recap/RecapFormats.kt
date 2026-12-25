package com.pixel.player.presentation.recap

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalResources
import com.pixel.player.R
import com.pixel.player.utils.formatListeningDurationCompact
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

// The recap's single say on how listening time reads. Slides and the share card go through
// these helpers instead of picking a Formats.kt style each, so they cannot drift apart again.

/**
 * A listening duration as every recap slide writes it: the compact style the Stats screen
 * uses ("2h 19m"), so a recap figure reads exactly like the same figure in the Stats year view.
 */
internal fun formatRecapDuration(resources: Resources, milliseconds: Long): String =
    formatListeningDurationCompact(resources, milliseconds)

@Composable
@ReadOnlyComposable
internal fun formatRecapDuration(milliseconds: Long): String =
    formatRecapDuration(LocalResources.current, milliseconds)

/**
 * Whole minutes of listening, as the minutes slide counts up to and the share card shows.
 * Rounds down like [formatRecapDuration], so "1h 20m" elsewhere is 80 here, never 81.
 */
internal fun recapListenedMinutes(milliseconds: Long): Long = TimeUnit.MILLISECONDS.toMinutes(milliseconds)

/**
 * [milliseconds] as the nearest whole number of [unit]s, for "that's about 2 days"; null when it
 * is not even one full unit.
 */
internal fun recapNearestWhole(milliseconds: Long, unit: TimeUnit): Int? {
    val unitMs = unit.toMillis(1)
    return if (milliseconds < unitMs) null else (milliseconds.toDouble() / unitMs).roundToInt()
}

/**
 * What a chart of listening durations reads out to screen readers in place of its bars: every
 * entry of [values] with any listening as "label: duration", in chart order, so no amount is
 * only visible. [labels] names the entries of [values] position by position.
 */
internal fun recapChartEntries(resources: Resources, labels: List<String>, values: List<Long>): List<String> =
    labels.zip(values).mapNotNull { (label, milliseconds) ->
        if (milliseconds <= 0L) return@mapNotNull null
        resources.getString(R.string.recap_cd_chart_entry, label, formatRecapDuration(resources, milliseconds))
    }
