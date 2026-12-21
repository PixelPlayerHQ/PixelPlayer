package com.lostf1sh.pixelplayeross.presentation.settings.search

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.presentation.components.MixPolygonShape
import com.lostf1sh.pixelplayeross.presentation.components.StaggeredPillRows

// What the search overlay shows before anything is typed: the searches already made, and a
// few places worth looking. Both are pill rows, so the blank area reads as a shelf of
// shortcuts rather than an empty page.

private val PillRowHeight = 48.dp
private val SectionSpacing = 20.dp
private val HeaderInset = 8.dp
private const val MaxSuggestions = 9

/**
 * Both shelves in one scrollable column. [contentPadding] is the overlay's gutter: the pill
 * rows scroll edge to edge and only start and end inside it.
 */
@Composable
fun SettingsSearchIdleContent(
    history: List<String>,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClearHistory: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val direction = LocalLayoutDirection.current
    val gutter = PaddingValues(
        start = contentPadding.calculateLeftPadding(direction),
        end = contentPadding.calculateRightPadding(direction),
    )
    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(SectionSpacing),
    ) {
        SettingsSearchHistory(history, onPick, onRemove, onClearHistory, gutter)
        SettingsSearchSuggestions(history, onPick, gutter)
    }
}

/** The last searches, newest first, each removable on its own. Absent while there are none. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSearchHistory(
    history: List<String>,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
    contentPadding: PaddingValues,
) {
    val motion = remember { MotionScheme.expressive() }
    // The shelf shrinks away when the last entry goes, so it keeps showing that entry meanwhile.
    var lastShown by remember { mutableStateOf(history) }
    SideEffect {
        if (history.isNotEmpty() && lastShown != history) {
            lastShown = history
        }
    }
    val shown = if (history.isNotEmpty()) history else lastShown
    AnimatedVisibility(
        visible = history.isNotEmpty(),
        enter = fadeIn(motion.defaultEffectsSpec()) + expandVertically(motion.defaultSpatialSpec()),
        exit = fadeOut(motion.fastEffectsSpec()) + shrinkVertically(motion.fastSpatialSpec()),
    ) {
        val direction = LocalLayoutDirection.current
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = contentPadding.calculateLeftPadding(direction),
                        end = contentPadding.calculateRightPadding(direction),
                    )
                    .padding(horizontal = HeaderInset),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ShelfTitle(stringResource(R.string.settings_search_recent_title))
                Text(
                    text = stringResource(R.string.settings_search_clear_history),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onClear)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            // At most six entries: two rows keep the shelf short enough to sit above the keyboard.
            val perRow = if (shown.size > 3) (shown.size + 1) / 2 else shown.size
            StaggeredPillRows(
                rows = shown.chunked(perRow.coerceAtLeast(1)),
                itemWidth = null,
                itemKey = { it },
                rowHeight = PillRowHeight,
                contentPadding = contentPadding,
            ) { query, pillModifier ->
                SettingsSearchPill(
                    label = query,
                    icon = Icons.Rounded.History,
                    polygon = MaterialShapes.Circle,
                    iconContainer = MaterialTheme.colorScheme.primaryContainer,
                    iconTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    onClick = { onPick(query) },
                    modifier = pillModifier,
                    onRemove = { onRemove(query) },
                    removeDescription = stringResource(R.string.settings_search_remove_recent, query),
                )
            }
        }
    }
}

/** A handful of settings people look for, minus whatever the history already offers. */
@Composable
private fun SettingsSearchSuggestions(
    history: List<String>,
    onPick: (String) -> Unit,
    contentPadding: PaddingValues,
) {
    val suggestions = remember { settingsSearchSuggestions() }
    val labels = suggestions.map { stringResource(it.label) }
    val visible = suggestions.indices.filter { index ->
        history.none { it.equals(labels[index], ignoreCase = true) }
    }.take(MaxSuggestions)
    if (visible.isEmpty()) return
    val direction = LocalLayoutDirection.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ShelfTitle(
            text = stringResource(R.string.settings_search_suggestions_title),
            modifier = Modifier
                .padding(
                    start = contentPadding.calculateLeftPadding(direction),
                    end = contentPadding.calculateRightPadding(direction),
                )
                .padding(horizontal = HeaderInset),
        )
        // Three rows, filled in reading order so each carries about the same weight.
        val perRow = (visible.size + 2) / 3
        StaggeredPillRows(
            rows = visible.chunked(perRow.coerceAtLeast(1)),
            itemWidth = null,
            itemKey = { it },
            rowHeight = PillRowHeight,
            contentPadding = contentPadding,
        ) { index, pillModifier ->
            val suggestion = suggestions[index]
            SettingsSearchPill(
                label = labels[index],
                icon = suggestion.icon,
                polygon = suggestion.polygon,
                iconContainer = MaterialTheme.colorScheme.secondaryContainer,
                iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                onClick = { onPick(labels[index]) },
                modifier = pillModifier,
            )
        }
    }
}

@Composable
private fun ShelfTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier,
    )
}

/**
 * One pill: a shaped icon well and a label. With [onRemove] it gains a trailing close target
 * that acts on its own, so tapping the label still searches.
 */
@Composable
private fun SettingsSearchPill(
    label: String,
    icon: ImageVector,
    polygon: RoundedPolygon,
    iconContainer: Color,
    iconTint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onRemove: (() -> Unit)? = null,
    removeDescription: String? = null,
) {
    val colors = MaterialTheme.colorScheme
    val wellShape = remember(polygon) { MixPolygonShape(polygon) }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = colors.surfaceContainer,
    ) {
        Row(
            modifier = Modifier.fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onClick)
                    .padding(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier.size(36.dp).clip(wellShape).background(iconContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = iconTint)
                }
                Text(
                    text = label,
                    modifier = Modifier.padding(end = if (onRemove == null) 10.dp else 4.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onRemove != null) {
                Box(
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .size(32.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = removeDescription, onClick = onRemove),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = removeDescription,
                        modifier = Modifier.size(18.dp),
                        tint = colors.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private class SettingsSearchSuggestion(
    @StringRes val label: Int,
    val icon: ImageVector,
    val polygon: RoundedPolygon,
)

/** Labels are the titles of registered settings, so every suggestion finds its setting. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private fun settingsSearchSuggestions(): List<SettingsSearchSuggestion> = listOf(
    SettingsSearchSuggestion(R.string.setcat_app_theme_label, Icons.Rounded.Palette, MaterialShapes.Cookie4Sided),
    SettingsSearchSuggestion(R.string.setcat_crossfade_label, Icons.Rounded.SwapHoriz, MaterialShapes.PuffyDiamond),
    SettingsSearchSuggestion(R.string.settings_category_equalizer_title, Icons.Rounded.GraphicEq, MaterialShapes.Circle),
    SettingsSearchSuggestion(R.string.setcat_lyrics_title, Icons.Rounded.Lyrics, MaterialShapes.Cookie4Sided),
    SettingsSearchSuggestion(R.string.setcat_audio_output_mode_title, Icons.Rounded.Speaker, MaterialShapes.PuffyDiamond),
    SettingsSearchSuggestion(R.string.setcat_haptic_feedback_title, Icons.Rounded.Vibration, MaterialShapes.Circle),
    SettingsSearchSuggestion(R.string.setcat_app_language_label, Icons.Rounded.Language, MaterialShapes.Cookie4Sided),
    SettingsSearchSuggestion(R.string.blur_settings_title, Icons.Rounded.BlurOn, MaterialShapes.PuffyDiamond),
    SettingsSearchSuggestion(R.string.presentation_batch_f_refresh_library_title, Icons.Rounded.Refresh, MaterialShapes.Circle),
    SettingsSearchSuggestion(R.string.setcat_export_backup_title, Icons.Rounded.Backup, MaterialShapes.Cookie4Sided),
    SettingsSearchSuggestion(R.string.setcat_replaygain_enable_title, Icons.Rounded.Tune, MaterialShapes.PuffyDiamond),
)
