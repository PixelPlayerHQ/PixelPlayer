package com.lostf1sh.pixelplayeross.presentation.radio

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.radio.RadioCountry
import com.lostf1sh.pixelplayeross.data.radio.RadioStation
import kotlinx.collections.immutable.ImmutableList
import timber.log.Timber
import java.text.NumberFormat

/** Everything known about a station, with play, favorite and homepage actions. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            RadioStationArtwork(favicon = station.favicon, size = 128.dp, shape = RoundedCornerShape(36.dp))
            Spacer(Modifier.height(16.dp))
            Text(
                text = station.name,
                style = MaterialTheme.typography.headlineSmallEmphasized,
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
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
                    onClick = { onPlay(station) },
                    modifier = Modifier.weight(1.6f).height(56.dp),
                    shape = RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp, topEnd = 8.dp, bottomEnd = 8.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.radio_action_play), fontWeight = FontWeight.SemiBold)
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
                        shape = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 28.dp, bottomEnd = 28.dp),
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
                        SuggestionChip(onClick = { onTagClick(tag) }, label = { Text(radioTagLabel(tag)) })
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            val numbers = remember { NumberFormat.getIntegerInstance() }
            val details = listOfNotNull(
                station.country?.let { R.string.radio_detail_country to it },
                station.language?.let { R.string.radio_detail_language to it.replaceFirstChar(Char::titlecase) },
                listOfNotNull(station.codec, station.bitrateKbps.takeIf { it > 0 }?.let { "$it kbps" })
                    .takeIf { it.isNotEmpty() }
                    ?.let { R.string.radio_detail_format to it.joinToString(" · ") },
                (R.string.radio_detail_votes to numbers.format(station.votes)),
                (R.string.radio_detail_listeners to numbers.format(station.clickCount)),
            )
            details.forEach { (label, value) ->
                ListItem(
                    headlineContent = { Text(value) },
                    overlineContent = { Text(stringResource(label)) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                )
            }
        }
    }
}

/** Searchable list of the countries Radio Browser has stations for. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RadioCountrySheet(
    countries: RadioLoad<ImmutableList<RadioCountry>>,
    selectedCode: String,
    onLoad: () -> Unit,
    onSelect: (RadioCountry) -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) { onLoad() }
    var filter by rememberSaveable { mutableStateOf("") }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().heightIn(min = 320.dp)) {
            Text(
                text = stringResource(R.string.radio_choose_country),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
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
                    TextButton(onClick = onLoad) { Text(stringResource(R.string.radio_retry)) }
                }
                is RadioLoad.Ready -> {
                    val visible = remember(countries.value, filter) {
                        val needle = filter.trim()
                        if (needle.isEmpty()) countries.value
                        else countries.value.filter {
                            it.name.contains(needle, ignoreCase = true) || it.code.equals(needle, ignoreCase = true)
                        }
                    }
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 24.dp),
                        modifier = Modifier.navigationBarsPadding(),
                    ) {
                        items(visible, key = { it.code }, contentType = { "radio_country" }) { country ->
                            ListItem(
                                headlineContent = { Text(country.name) },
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
                                modifier = Modifier.clickable { onSelect(country) },
                            )
                        }
                    }
                }
            }
        }
    }
}
