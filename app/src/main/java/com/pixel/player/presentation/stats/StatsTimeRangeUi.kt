package com.pixel.player.presentation.stats

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import com.pixel.player.data.stats.StatsTimeRange
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.Month
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle

@StringRes
fun StatsTimeRange.displayNameRes(): Int = when (this) {
    StatsTimeRange.DAY -> R.string.presentation_batch_g_stats_range_today
    StatsTimeRange.WEEK -> R.string.presentation_batch_g_stats_range_week_to_date
    StatsTimeRange.MONTH -> R.string.presentation_batch_g_stats_range_month_to_date
    StatsTimeRange.YEAR -> R.string.presentation_batch_g_stats_range_year_to_date
    StatsTimeRange.ALL -> R.string.presentation_batch_g_stats_range_all_time
}

/**
 * The name of the timeline entry at [position] of this range, in the current language and clock
 * format. Days and months use their standalone form: Russian would otherwise show "мая" ("of May").
 */
@Composable
@ReadOnlyComposable
fun StatsTimeRange.timelineLabel(position: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    return when (this) {
        StatsTimeRange.DAY ->
            if (DateFormat.is24HourFormat(LocalContext.current)) {
                String.format(locale, "%02d:00", position)
            } else {
                LocalTime.of(position, 0).format(DateTimeFormatter.ofPattern("h a", locale))
            }
        StatsTimeRange.WEEK -> DayOfWeek.of(position).getDisplayName(TextStyle.SHORT_STANDALONE, locale)
        StatsTimeRange.MONTH -> stringResource(R.string.presentation_batch_g_stats_week_label, position)
        // Only the abbreviation dot goes: cut to three letters, French "juin" and "juil." are the same.
        StatsTimeRange.YEAR -> Month.of(position).getDisplayName(TextStyle.SHORT_STANDALONE, locale).trimEnd('.')
        StatsTimeRange.ALL -> position.toString()
    }
}

/** The full name of this weekday in the current language, to stand on its own. */
@Composable
@ReadOnlyComposable
fun DayOfWeek.localizedName(): String {
    val locale = LocalConfiguration.current.locales[0]
    return getDisplayName(TextStyle.FULL_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }
}
