package com.pixel.player.presentation.settings.search

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.presentation.model.SettingsCategory
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.screens.ExpressiveSettingsGroup
import com.pixel.player.presentation.screens.iconTone
import com.pixel.player.presentation.screens.settingsAccentColor
import com.pixel.player.presentation.screens.settingsGroupItemShape
import com.pixel.player.presentation.viewmodel.SettingsUiState
import com.pixel.player.presentation.viewmodel.SettingsViewModel

@Composable
fun SettingsSearchResultsContent(
    query: String,
    results: List<SearchResultSection>,
    uiState: SettingsUiState,
    settingsViewModel: SettingsViewModel,
    navController: NavController,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    /** Called when a result is opened, so the query that found it can be remembered. */
    onResultClick: () -> Unit = {}
) {
    if (results.isEmpty()) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(contentPadding),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(32.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SearchOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.settings_search_no_results, query),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        return
    }

    LazyColumn(
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier.fillMaxSize()
    ) {
        // Group items by category across all sections
        val seenKeys = mutableSetOf<String>()
        val groupedByCategory = mutableMapOf<SettingsCategory, MutableList<SearchResultItem>>()
        for (section in results) {
            for (resItem in section.items) {
                if (seenKeys.add(resItem.spec.itemKey)) {
                    groupedByCategory.getOrPut(resItem.spec.category) { mutableListOf() }.add(resItem)
                }
            }
        }

        groupedByCategory.forEach { (category, items) ->
            item {
                Text(
                    text = stringResource(category.titleRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }

            item {
                val colorScheme = MaterialTheme.colorScheme
                ExpressiveSettingsGroup {
                    items.forEachIndexed { index, resultItem ->
                        val spec = resultItem.spec
                        val accentColor = colorScheme.settingsAccentColor(spec.category.iconTone)
                        val total = items.size
                        val shape = settingsGroupItemShape(index, total)
                        val openSetting: () -> Unit = {
                            onResultClick()
                            navController.navigateSafely(
                                SettingsRegistry.shownSetting(spec, uiState).createNavigationRoute()
                            )
                        }

                        when (spec.type) {
                            SettingType.SWITCH -> {
                                val isChecked = spec.getValue?.invoke(uiState) ?: false
                                SearchResultSwitchItem(
                                    title = resultItem.matchedTitle,
                                    subtitle = resultItem.matchedSubtitle,
                                    accentColor = accentColor,
                                    checked = isChecked,
                                    enabled = spec.isAvailable(uiState),
                                    onToggle = { checked ->
                                        spec.onToggle?.invoke(settingsViewModel, checked)
                                    },
                                    onCardClick = openSetting,
                                    shape = shape
                                )
                            }
                            SettingType.NAVIGABLE_CARD -> {
                                SearchResultNavigableItem(
                                    title = resultItem.matchedTitle,
                                    subtitle = resultItem.matchedSubtitle,
                                    accentColor = accentColor,
                                    onClick = openSetting,
                                    shape = shape
                                )
                            }
                            SettingType.ACTION -> {
                                SearchResultNavigableItem(
                                    title = resultItem.matchedTitle,
                                    subtitle = resultItem.matchedSubtitle,
                                    accentColor = accentColor,
                                    onClick = {
                                        onResultClick()
                                        spec.onAction?.invoke(navController) ?: run {
                                            navController.navigateSafely(spec.createNavigationRoute())
                                        }
                                    },
                                    shape = shape
                                )
                            }
                        }

                        if (index < total - 1) {
                            Spacer(modifier = Modifier.height(2.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchResultSwitchItem(
    title: String,
    subtitle: String?,
    accentColor: Color,
    checked: Boolean,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit,
    onCardClick: () -> Unit,
    shape: androidx.compose.ui.graphics.Shape
) {
    Surface(
        onClick = onCardClick,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .heightIn(min = 24.dp, max = 48.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Switch(
                checked = checked,
                onCheckedChange = onToggle,
                enabled = enabled,
                thumbContent = {
                    AnimatedContent(
                        targetState = checked,
                        transitionSpec = { fadeIn(tween(100)) togetherWith fadeOut(tween(100)) },
                        label = "search_switch_thumb_icon"
                    ) { isChecked ->
                        Icon(
                            imageVector = if (isChecked) Icons.Rounded.Check else Icons.Rounded.Close,
                            contentDescription = null,
                            modifier = Modifier.size(SwitchDefaults.IconSize)
                        )
                    }
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    checkedIconColor = MaterialTheme.colorScheme.primary,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurface,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                    uncheckedIconColor = MaterialTheme.colorScheme.surfaceVariant
                )
            )
        }
    }
}

@Composable
fun SearchResultNavigableItem(
    title: String,
    subtitle: String?,
    accentColor: Color,
    onClick: () -> Unit,
    shape: androidx.compose.ui.graphics.Shape
) {
    Surface(
        onClick = onClick,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(16.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .heightIn(min = 24.dp, max = 48.dp)
                    .clip(CircleShape)
                    .background(accentColor)
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
