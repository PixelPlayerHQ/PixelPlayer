package com.pixel.player.presentation.radio

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.pixel.player.R
import com.pixel.player.data.radio.RadioCountry
import com.pixel.player.data.radio.RadioStation
import com.pixel.player.data.radio.countryName
import com.pixel.player.presentation.components.AppModalBottomSheet
import com.pixel.player.presentation.components.ButtonLabel
import com.pixel.player.presentation.components.SegmentedActionGroup
import com.pixel.player.presentation.components.SheetTitle
import com.pixel.player.presentation.components.pressMorphClip
import com.pixel.player.presentation.components.rememberModalSheetState
import com.pixel.player.presentation.components.rememberSheetCloser
import com.pixel.player.presentation.utils.getSegmentedItemShape
import com.pixel.player.ui.theme.SegmentedRowCorner
import com.pixel.player.ui.theme.SegmentedRowGap
import kotlinx.collections.immutable.ImmutableList
import timber.log.Timber
import java.text.NumberFormat

private val LeadingActionShape =
    RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp, topEnd = 8.dp, bottomEnd = 8.dp)
private val TrailingActionShape =
    RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 28.dp, bottomEnd = 28.dp)
private val PressedActionShape = RoundedCornerShape(12.dp)
private val DetailRowShape = RoundedCornerShape(SegmentedRowCorner)

/** Everything known about a station, with play, favorite and homepage actions. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RadioStationSheet(
    station: RadioStation,
    isFavorite: Boolean,
    onPlay: (RadioStation) -> Unit,
    onToggleFavorite: (RadioStation) -> Unit,
    onTagClick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)
    AppModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RadioStationArtwork(favicon = station.favicon, size = 128.dp, shape = RoundedCornerShape(36.dp))
            Spacer(Modifier.height(16.dp))
            // Not a SheetTitle: station names come from the directory and can run on for lines.
            Text(
                text = station.name,
                style = MaterialTheme.typography.headlineSmallEmphasized,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            val description = radioStationSubtitle(station)
            if (description.isNotEmpty()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(20.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                Button(
                    onClick = { sheetCloser.close { onPlay(station) } },
                    modifier = Modifier.weight(1.6f).heightIn(min = 56.dp),
                    shapes = ButtonDefaults.shapes(shape = LeadingActionShape, pressedShape = PressedActionShape),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    ButtonLabel(
                        text = stringResource(R.string.radio_action_play),
                        style = MaterialTheme.typography.titleMediumEmphasized,
                    )
                }
                ToggleButton(
                    checked = isFavorite,
                    onCheckedChange = { onToggleFavorite(station) },
                    modifier = Modifier.weight(1f).height(56.dp),
                    shapes = if (station.homepage != null) {
                        ButtonGroupDefaults.connectedMiddleButtonShapes()
                    } else {
                        ButtonGroupDefaults.connectedTrailingButtonShapes()
                    },
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = stringResource(
                            if (isFavorite) R.string.radio_action_unfavorite else R.string.radio_action_favorite
                        ),
                    )
                }
                station.homepage?.let { homepage ->
                    FilledTonalButton(
                        onClick = {
                            try {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, homepage.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (e: ActivityNotFoundException) {
                                Timber.w(e, "No browser for station homepage")
                            }
                        },
                        modifier = Modifier.weight(1f).height(56.dp),
                        shapes = ButtonDefaults.shapes(shape = TrailingActionShape, pressedShape = PressedActionShape),
                        contentPadding = PaddingValues(0.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = stringResource(R.string.radio_action_homepage),
                        )
                    }
                }
            }

            if (station.tags.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    station.tags.forEach { tag ->
                        SuggestionChip(
                            onClick = { sheetCloser.close { onTagClick(tag) } },
                            label = { Text(radioTagLabel(tag)) },
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            val numbers = remember { NumberFormat.getIntegerInstance() }
            val locale = LocalConfiguration.current.locales[0]
            val details = listOfNotNull(
                station.countryName(locale)?.let { R.string.radio_detail_country to it },
                station.language?.let { R.string.radio_detail_language to it.replaceFirstChar(Char::titlecase) },
                listOfNotNull(station.codec, station.bitrateKbps.takeIf { it > 0 }?.let { "$it kbps" })
                    .takeIf { it.isNotEmpty() }
                    ?.let { R.string.radio_detail_format to it.joinToString(" · ") },
                (R.string.radio_detail_votes to numbers.format(station.votes)),
                (R.string.radio_detail_listeners to numbers.format(station.clickCount)),
            )
            SegmentedActionGroup {
                details.forEach { (label, value) ->
                    ListItem(
                        modifier = Modifier.clip(DetailRowShape),
                        overlineContent = { Text(stringResource(label)) },
                        colors = ListItemDefaults.colors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        ),
                    ) {
                        Text(value)
                    }
                }
            }
        }
    }
}

/** Searchable list of the countries Radio Browser has stations for. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RadioCountrySheet(
    countries: RadioLoad<ImmutableList<RadioCountry>>,
    selectedCode: String?,
    onLoad: () -> Unit,
    onSelect: (RadioCountry) -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) { onLoad() }
    var filter by rememberSaveable { mutableStateOf("") }
    val locale = LocalConfiguration.current.locales[0]
    val sheetState = rememberModalSheetState()
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)
    AppModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(Modifier.fillMaxWidth().heightIn(min = 320.dp)) {
            SheetTitle(
                text = stringResource(R.string.radio_choose_country),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 8.dp),
            )
            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                placeholder = { Text(stringResource(R.string.radio_search_countries)) },
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
            when (countries) {
                RadioLoad.Idle, RadioLoad.Loading -> Box(
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) { LoadingIndicator() }
                RadioLoad.Failed -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(R.string.radio_error_loading))
                    TextButton(onClick = onLoad, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.radio_retry))
                    }
                }
                is RadioLoad.Ready -> {
                    val choices = remember(countries.value, locale) { countryChoices(countries.value, locale) }
                    val visible = remember(choices, filter) { choices.matching(filter) }
                    if (visible.isEmpty()) {
                        Text(
                            text = stringResource(R.string.radio_no_country_results),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                        )
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(SegmentedRowGap),
                        modifier = Modifier.navigationBarsPadding(),
                    ) {
                        itemsIndexed(
                            visible,
                            key = { _, choice -> choice.country.code },
                            contentType = { _, _ -> "radio_country" },
                        ) { index, choice ->
                            val country = choice.country
                            val interactionSource = remember { MutableInteractionSource() }
                            ListItem(
                                onClick = { sheetCloser.close { onSelect(country) } },
                                interactionSource = interactionSource,
                                modifier = Modifier
                                    // Adds the outer corners of the list to the ones the row draws itself.
                                    .clip(getSegmentedItemShape(index, visible.size))
                                    .pressMorphClip(interactionSource),
                                colors = ListItemDefaults.colors(
                                    containerColor = if (country.code == selectedCode) {
                                        MaterialTheme.colorScheme.secondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                ),
                                supportingContent = {
                                    Text(
                                        pluralStringResource(
                                            R.plurals.radio_station_count,
                                            country.stationCount,
                                            country.stationCount,
                                        )
                                    )
                                },
                                trailingContent = if (country.code == selectedCode) {
                                    { Icon(Icons.Rounded.Check, contentDescription = null) }
                                } else {
                                    null
                                },
                            ) {
                                Text(choice.name)
                            }
                        }
                    }
                }
            }
        }
    }
}
