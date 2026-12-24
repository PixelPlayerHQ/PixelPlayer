package com.pixel.player.presentation.components

import com.pixel.player.ui.theme.appCornerShape
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.data.stats.StatsTimeRange
import com.pixel.player.presentation.stats.displayNameRes
import com.pixel.player.presentation.stats.timelineLabel
import com.pixel.player.presentation.viewmodel.HomeStatsOverviewState
import com.pixel.player.utils.formatListeningDurationCompact
import com.pixel.player.utils.formatListeningDurationLong
import java.time.DayOfWeek
import java.time.Month
import java.time.format.TextStyle as DateTextStyle
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import androidx.compose.runtime.remember

private enum class OverviewContentKey { Loading, Empty, Ready }

private const val MAX_OVERVIEW_BARS = 7
private const val PLACEHOLDER_BARS = 5

/**
 * Home entry point to the Stats screen. It is shown in every state, including before any
 * listening history exists, and opens Stats when tapped.
 */
@Composable
fun StatsOverviewCard(
    state: HomeStatsOverviewState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val summary = (state as? HomeStatsOverviewState.Ready)?.summary
    val contentKey = when (state) {
        HomeStatsOverviewState.Loading -> OverviewContentKey.Loading
        HomeStatsOverviewState.Empty -> OverviewContentKey.Empty
        is HomeStatsOverviewState.Ready -> OverviewContentKey.Ready
    }
    val containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val shape = appCornerShape(28.dp)

    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        onClick = onClick
    ) {
        Box(
            modifier = Modifier
                .background(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.07f)
                )
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(color = MaterialTheme.colorScheme.surfaceContainer),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        Modifier.padding(start = 24.dp, top = 24.dp, bottom = 24.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.presentation_batch_g_stats_overview_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource((summary?.range ?: StatsTimeRange.WEEK).displayNameRes()),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box(
                        modifier = Modifier
                            .padding(end = 24.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                // Keyed on the kind of content, so a refreshed summary updates in place
                // instead of fading the whole card out and back in.
                Crossfade(
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
                    targetState = contentKey,
                    label = "stats_overview_content"
                ) { key ->
                    when (key) {
                        OverviewContentKey.Loading -> PlaceholderOverviewContent()
                        OverviewContentKey.Empty -> EmptyOverviewContent()
                        OverviewContentKey.Ready -> {
                            if (summary != null) {
                                OverviewContent(summary)
                            } else {
                                // Only reached while a Ready -> Empty change fades out.
                                PlaceholderOverviewContent()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewContent(summary: PlaybackStatsRepository.PlaybackStatsSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            text = formatListeningDurationLong(summary.totalDurationMs),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
        )
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val spacing = 24.dp
            // Half the width each, and below one another when a label needs more than its half. The
            // 1 dp keeps two rounded halves from exceeding the width.
            val columnModifier = Modifier.widthIn(min = (maxWidth - spacing) / 2 - 1.dp)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(spacing),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = columnModifier) {
                    Text(
                        text = stringResource(R.string.presentation_batch_g_stats_overview_total_plays),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = summary.totalPlayCount.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Column(modifier = columnModifier) {
                    Text(
                        text = stringResource(R.string.presentation_batch_g_stats_overview_avg_per_day),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatListeningDurationCompact(summary.averageDailyDurationMs),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
        val topTrack = summary.topSongs.firstOrNull()
        if (topTrack != null) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.presentation_batch_g_stats_overview_top_track),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = topTrack.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = pluralStringResource(
                        R.plurals.presentation_batch_g_stats_overview_top_track_line,
                        topTrack.playCount,
                        topTrack.artist,
                        topTrack.playCount
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        MiniListeningTimeline(summary)
    }
}

@Composable
private fun EmptyOverviewContent() {
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.BarChart,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.presentation_batch_g_stats_empty_no_timeline_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.presentation_batch_g_stats_empty_no_timeline_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        // Faded empty bars keep the card about as tall as the loading and ready states.
        Box(modifier = Modifier.alpha(0.5f)) {
            MiniListeningTimeline(null)
        }
    }
}

@Composable
private fun PlaceholderOverviewContent() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlaceholderLine(width = 140.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            PlaceholderLine(width = 60.dp)
            PlaceholderLine(width = 60.dp)
        }
        PlaceholderLine(width = 120.dp)
        MiniListeningTimeline(null)
    }
}

@Composable
private fun MiniListeningTimeline(summary: PlaybackStatsRepository.PlaybackStatsSummary?) {
    val timeline = remember(summary) { (summary?.timeline ?: emptyList()).toImmutableList() }
    if (summary?.range == StatsTimeRange.MONTH && timeline.isNotEmpty()) {
        MonthlyHorizontalListeningTimeline(timeline)
        return
    }
    val bars = remember(timeline) { overviewBars(timeline) }
    val maxDuration = bars.maxOfOrNull { it.totalDurationMs }?.takeIf { it > 0 } ?: 1L
    val labelStyle = MaterialTheme.typography.labelSmall
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val spacing = 12.dp
        val barCount = if (bars.isEmpty()) PLACEHOLDER_BARS else bars.size
        val barWidth = (maxWidth - spacing * (barCount - 1)) / barCount
        val labels = rememberBarLabels(bars, summary?.range, labelStyle, barWidth)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 96.dp),
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalAlignment = Alignment.Bottom
        ) {
            repeat(barCount) { position ->
                val heightFraction = bars.getOrNull(position)
                    ?.let { (it.totalDurationMs.toFloat() / maxDuration.toFloat()).coerceIn(0f, 1f) }
                    ?: 0.1f
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Bottom,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height((70.dp * heightFraction).coerceAtLeast(10.dp))
                            .clip(CircleShape)
                            .background(
                                color = MaterialTheme.colorScheme.primary
                            )
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = labels.getOrNull(position).orEmpty(),
                        style = labelStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip
                    )
                }
            }
        }
    }
}

/**
 * The part of [timeline] the card has room for. A year has more months than fit, so the bars end no
 * later than needed to show its latest listening.
 */
internal fun overviewBars(
    timeline: List<PlaybackStatsRepository.TimelineEntry>
): List<PlaybackStatsRepository.TimelineEntry> {
    val latestActive = timeline.indexOfLast { it.totalDurationMs > 0L }
    val first = (latestActive - (MAX_OVERVIEW_BARS - 1)).coerceAtLeast(0)
    return timeline.drop(first).take(MAX_OVERVIEW_BARS)
}

/** Day and month names, cut to their first letter when any of them is wider than its bar. */
@Composable
private fun rememberBarLabels(
    bars: List<PlaybackStatsRepository.TimelineEntry>,
    range: StatsTimeRange?,
    style: TextStyle,
    barWidth: Dp
): List<String> {
    val textMeasurer = rememberTextMeasurer(cacheSize = 0)
    val barWidthPx = with(LocalDensity.current) { barWidth.toPx() }
    val locale = LocalConfiguration.current.locales[0]
    val labels = if (range == null) emptyList() else bars.map { range.timelineLabel(it.position) }
    return remember(labels, bars, range, locale, style, barWidthPx, textMeasurer) {
        val allFit = labels.all { label ->
            textMeasurer.measure(text = label, style = style, softWrap = false).size.width <= barWidthPx
        }
        when {
            allFit -> labels
            range == StatsTimeRange.WEEK ->
                bars.map { DayOfWeek.of(it.position).getDisplayName(DateTextStyle.NARROW, locale) }
            range == StatsTimeRange.YEAR ->
                bars.map { Month.of(it.position).getDisplayName(DateTextStyle.NARROW, locale) }
            else -> labels
        }
    }
}

@Composable
private fun MonthlyHorizontalListeningTimeline(
    timeline: ImmutableList<PlaybackStatsRepository.TimelineEntry>
) {
    val maxDuration = timeline.maxOfOrNull { it.totalDurationMs }?.takeIf { it > 0 } ?: 1L
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        timeline.forEach { entry ->
            val widthFraction = (entry.totalDurationMs.toFloat() / maxDuration.toFloat())
                .coerceIn(0f, 1f)
                .takeIf { it > 0f }
                ?: 0.06f
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 21.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    // Room for localized week labels such as "Settimana 1".
                    modifier = Modifier.widthIn(min = 56.dp, max = 88.dp),
                    text = StatsTimeRange.MONTH.timelineLabel(entry.position),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(12.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(widthFraction)
                            .height(12.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaceholderLine(width: Dp) {
    Box(
        modifier = Modifier
            .width(width)
            .height(18.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
    )
}
