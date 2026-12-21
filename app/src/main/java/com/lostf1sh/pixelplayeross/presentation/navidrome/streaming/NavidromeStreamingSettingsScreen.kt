package com.lostf1sh.pixelplayeross.presentation.navidrome.streaming

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeStreamFormat
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeTranscodeProfile
import com.lostf1sh.pixelplayeross.data.preferences.NavidromeStreamingPreferencesRepository.Target
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerHeight
import com.lostf1sh.pixelplayeross.presentation.screens.SettingsSection
import com.lostf1sh.pixelplayeross.presentation.screens.ThemeSelectorItem
import com.lostf1sh.pixelplayeross.presentation.settings.search.settingHighlight
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans

/** Settings search keys of the three profile rows. */
object NavidromeStreamingSettingKeys {
    const val UNMETERED = "item_navidrome_streaming_unmetered"
    const val METERED = "item_navidrome_streaming_metered"
    const val DOWNLOAD = "item_navidrome_streaming_download"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NavidromeStreamingSettingsScreen(
    onBack: () -> Unit,
    highlightKey: String? = null,
    viewModel: NavidromeStreamingSettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val supportedFormats = viewModel.supportedFormats

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.navidrome_streaming_title),
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = onBack,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.auth_cd_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(bottom = MiniPlayerHeight + 16.dp)
        ) {
            item(key = "note") {
                Text(
                    text = stringResource(
                        if (supportedFormats.isEmpty()) {
                            R.string.navidrome_streaming_no_transcoding
                        } else {
                            R.string.navidrome_streaming_note
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp)
                )
            }
            item(key = "unmetered") {
                ProfileSection(
                    title = stringResource(R.string.navidrome_streaming_unmetered_section),
                    description = stringResource(R.string.navidrome_streaming_unmetered_desc),
                    icon = Icons.Rounded.Wifi,
                    itemKey = NavidromeStreamingSettingKeys.UNMETERED,
                    highlightKey = highlightKey,
                    profile = settings.unmetered,
                    supportedFormats = supportedFormats,
                    onFormatChange = { viewModel.setFormat(Target.UNMETERED, it) },
                    onBitRateChange = { viewModel.setBitRate(Target.UNMETERED, it) }
                )
            }
            item(key = "metered") {
                ProfileSection(
                    title = stringResource(R.string.navidrome_streaming_metered_section),
                    description = stringResource(R.string.navidrome_streaming_metered_desc),
                    icon = Icons.Rounded.SignalCellularAlt,
                    itemKey = NavidromeStreamingSettingKeys.METERED,
                    highlightKey = highlightKey,
                    profile = settings.metered,
                    supportedFormats = supportedFormats,
                    onFormatChange = { viewModel.setFormat(Target.METERED, it) },
                    onBitRateChange = { viewModel.setBitRate(Target.METERED, it) }
                )
            }
            item(key = "download") {
                ProfileSection(
                    title = stringResource(R.string.navidrome_streaming_download_section),
                    description = stringResource(R.string.navidrome_streaming_download_desc),
                    icon = Icons.Rounded.CloudDownload,
                    itemKey = NavidromeStreamingSettingKeys.DOWNLOAD,
                    highlightKey = highlightKey,
                    profile = settings.download,
                    supportedFormats = supportedFormats,
                    onFormatChange = { viewModel.setFormat(Target.DOWNLOAD, it) },
                    onBitRateChange = { viewModel.setBitRate(Target.DOWNLOAD, it) }
                )
            }
        }
    }
}

@Composable
private fun ProfileSection(
    title: String,
    description: String,
    icon: ImageVector,
    itemKey: String,
    highlightKey: String?,
    profile: NavidromeTranscodeProfile,
    supportedFormats: Set<NavidromeStreamFormat>,
    onFormatChange: (NavidromeStreamFormat) -> Unit,
    onBitRateChange: (Int) -> Unit
) {
    val unsupportedKeys = NavidromeStreamFormat.entries
        .filter { it != NavidromeStreamFormat.ORIGINAL && it !in supportedFormats }
        .mapTo(mutableSetOf()) { it.storageKey }
    val unsupportedText = stringResource(R.string.navidrome_streaming_format_unsupported)
    SettingsSection(title = title, icon = {}) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ThemeSelectorItem(
                label = stringResource(R.string.navidrome_streaming_format_title),
                description = description,
                options = formatOptions(),
                optionDescriptions = formatDescriptions() + unsupportedKeys.associateWith { unsupportedText },
                disabledOptionKeys = unsupportedKeys,
                selectedKey = profile.format.storageKey,
                onSelectionChanged = { onFormatChange(NavidromeStreamFormat.fromStorageKey(it)) },
                leadingIcon = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                modifier = Modifier.settingHighlight(itemKey = itemKey, highlightKey = highlightKey)
            )
            if (!profile.isOriginal) {
                val bitRateLabel = stringResource(R.string.navidrome_streaming_bitrate_value)
                ThemeSelectorItem(
                    label = stringResource(R.string.navidrome_streaming_bitrate_title),
                    description = stringResource(R.string.navidrome_streaming_bitrate_desc),
                    options = NavidromeTranscodeProfile.BITRATE_OPTIONS_KBPS
                        .associate { it.toString() to bitRateLabel.format(it) },
                    selectedKey = profile.bitRateKbps.toString(),
                    onSelectionChanged = { key -> key.toIntOrNull()?.let(onBitRateChange) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                )
            }
        }
    }
}

@Composable
private fun formatOptions(): Map<String, String> = linkedMapOf(
    NavidromeStreamFormat.ORIGINAL.storageKey to stringResource(R.string.navidrome_streaming_format_original),
    NavidromeStreamFormat.OPUS.storageKey to stringResource(R.string.navidrome_streaming_format_opus),
    NavidromeStreamFormat.MP3.storageKey to stringResource(R.string.navidrome_streaming_format_mp3),
    NavidromeStreamFormat.AAC.storageKey to stringResource(R.string.navidrome_streaming_format_aac)
)

@Composable
private fun formatDescriptions(): Map<String, String> = linkedMapOf(
    NavidromeStreamFormat.ORIGINAL.storageKey to stringResource(R.string.navidrome_streaming_format_original_desc),
    NavidromeStreamFormat.OPUS.storageKey to stringResource(R.string.navidrome_streaming_format_opus_desc),
    NavidromeStreamFormat.MP3.storageKey to stringResource(R.string.navidrome_streaming_format_mp3_desc),
    NavidromeStreamFormat.AAC.storageKey to stringResource(R.string.navidrome_streaming_format_aac_desc)
)

/** Text for a profile, e.g. "Original" or "Opus 128 kbps". */
@Composable
fun navidromeProfileLabel(profile: NavidromeTranscodeProfile): String {
    val format = formatOptions().getValue(profile.format.storageKey)
    return if (profile.isOriginal) format else stringResource(R.string.navidrome_streaming_profile_summary, format, profile.bitRateKbps)
}

/** Dashboard row opening [NavidromeStreamingSettingsScreen], summarising both network profiles. */
@Composable
fun NavidromeStreamingQualityCard(
    onClick: () -> Unit,
    shape: Shape,
    modifier: Modifier = Modifier,
    viewModel: NavidromeStreamingSettingsViewModel = hiltViewModel()
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Row(
            modifier = Modifier
                .clickable(onClick = onClick)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.navidrome_streaming_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = stringResource(
                        R.string.navidrome_streaming_card_summary,
                        navidromeProfileLabel(settings.unmetered),
                        navidromeProfileLabel(settings.metered)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = RoundedSans,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
