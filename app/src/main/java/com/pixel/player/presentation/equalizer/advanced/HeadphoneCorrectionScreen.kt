package com.pixel.player.presentation.equalizer.advanced

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.equalizer.AutoEqEntry
import com.pixel.player.data.equalizer.HeadphoneCorrection
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.pressMorphClip
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.presentation.utils.getSegmentedItemShape
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.ui.theme.SegmentedGroupCorner
import com.pixel.player.ui.theme.SegmentedRowCorner
import com.pixel.player.ui.theme.SegmentedRowGap

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HeadphoneCorrectionScreen(
    onBack: () -> Unit,
    highlightKey: String? = null,
    viewModel: HeadphoneCorrectionViewModel = hiltViewModel(),
) {
    LifecycleResumeEffect(viewModel) {
        viewModel.beginEditing()
        onPauseOrDispose { viewModel.endEditing() }
    }
    val correction by viewModel.correction.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searchState by viewModel.searchState.collectAsStateWithLifecycle()
    val selectedId = correction.profile?.id

    val lazyListState = rememberLazyListState()

    CollapsibleTopBarScreen(
        title = stringResource(R.string.headphone_correction_title),
        onBackClick = onBack,
        lazyListState = lazyListState,
    ) { topBar ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize().imePadding(),
            contentPadding = screenContentPadding(
                topBar = topBar,
                top = 8.dp,
                bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(SegmentedRowGap),
        ) {
            item(key = "active") {
                ActiveProfileCard(
                    correction = correction,
                    onEnabledChange = viewModel::setEnabled,
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .settingHighlight(
                            itemKey = AdvancedAudioSettingKeys.HEADPHONE_CORRECTION,
                            highlightKey = highlightKey,
                            shape = RoundedCornerShape(SegmentedGroupCorner),
                        ),
                )
            }
            item(key = "search") {
                SearchField(
                    query = query,
                    onQueryChange = viewModel::setQuery,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            when (val state = searchState) {
                HeadphoneSearchState.Loading -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator()
                    }
                }
                HeadphoneSearchState.Failed -> item(key = "failed") {
                    MessageText(stringResource(R.string.headphone_correction_load_failed))
                }
                is HeadphoneSearchState.Ready -> {
                    if (state.results.isEmpty()) {
                        item(key = "empty") {
                            MessageText(stringResource(R.string.headphone_correction_no_results, query.trim()))
                        }
                    }
                    itemsIndexed(state.results, key = { _, entry -> entry.id }, contentType = { _, _ -> "profile" }) { index, entry ->
                        ProfileRow(
                            entry = entry,
                            index = index,
                            count = state.results.size,
                            selected = entry.id == selectedId,
                            onClick = { viewModel.select(entry) },
                        )
                    }
                }
            }
            item(key = "attribution") {
                Text(
                    text = stringResource(R.string.headphone_correction_attribution),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 16.dp),
                )
            }
        }
    }
}

@Composable
private fun ActiveProfileCard(
    correction: HeadphoneCorrection,
    onEnabledChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = correction.profile
    Surface(
        color = if (correction.isActive) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        shape = RoundedCornerShape(SegmentedGroupCorner),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(20.dp)) {
                Icon(
                    Icons.Rounded.Headphones,
                    contentDescription = null,
                    tint = if (correction.isActive) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = profile?.name ?: stringResource(R.string.headphone_correction_none),
                        style = MaterialTheme.typography.titleLarge,
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (profile != null) {
                            stringResource(R.string.headphone_correction_profile_source, profile.source, profile.rig) + "\n" +
                                pluralStringResource(
                                    R.plurals.headphone_correction_profile_details,
                                    profile.filters.size,
                                    formatDb(profile.preampDb),
                                    profile.filters.size,
                                )
                        } else {
                            stringResource(R.string.headphone_correction_pick_hint)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (correction.isActive) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            if (profile != null) {
                // Picking headphones turns correction on; this row says so and turns it off or
                // back on without picking again.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = correction.enabled,
                            role = Role.Switch,
                            onValueChange = onEnabledChange,
                        )
                        .padding(start = 64.dp, end = 20.dp, bottom = 16.dp),
                ) {
                    Text(
                        text = stringResource(
                            if (correction.enabled) R.string.headphone_correction_on else R.string.headphone_correction_off
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = correction.enabled, onCheckedChange = null)
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    TextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text(stringResource(R.string.headphone_correction_search_hint)) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.headphone_correction_clear_search_cd))
                }
            }
        } else {
            null
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
        modifier = modifier.fillMaxWidth(),
    )
}

@Composable
private fun ProfileRow(entry: AutoEqEntry, index: Int, count: Int, selected: Boolean, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        shape = RectangleShape,
        interactionSource = interactionSource,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            // The first and last result close the group; the rows inside it morph while pressed.
            .clip(getSegmentedItemShape(index, count))
            .pressMorphClip(
                interactionSource = interactionSource,
                restCorner = if (selected) SegmentedGroupCorner else SegmentedRowCorner,
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.headphone_correction_profile_source, entry.source, entry.rig),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (entry.recommended) {
                Spacer(Modifier.width(8.dp))
                Surface(color = MaterialTheme.colorScheme.tertiaryContainer, shape = CircleShape) {
                    Text(
                        text = stringResource(R.string.headphone_correction_recommended),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.headphone_correction_selected_cd),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun MessageText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 28.dp, vertical = 16.dp),
    )
}
