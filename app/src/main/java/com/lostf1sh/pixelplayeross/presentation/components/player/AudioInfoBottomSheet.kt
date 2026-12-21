package com.lostf1sh.pixelplayeross.presentation.components.player

import android.content.ClipData
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.presentation.components.rememberModalSheetState
import com.lostf1sh.pixelplayeross.presentation.utils.SegmentedItemShapeDefaults
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans
import kotlinx.coroutines.launch

/**
 * Lune-style audio info sheet: a tile naming the quality class, then the stream details in one
 * segmented group, ending with the file path and a copy button.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AudioInfoBottomSheet(
    info: AudioQualityInfo,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalSheetState(skipPartiallyExpanded = true),
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.onSurfaceVariant.copy(alpha = 0.4f)) },
        containerColor = colors.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.audio_info_title),
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 4.dp, bottom = 16.dp)
                    .semantics { heading() }
            )
            QualityHeader(info)
            Spacer(Modifier.height(20.dp))
            AudioInfoRows(info)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun QualityHeader(info: AudioQualityInfo) {
    val colors = MaterialTheme.colorScheme
    val (titleRes, icon) = when (info.tier) {
        AudioQualityTier.HI_RES_LOSSLESS -> R.string.audio_quality_hi_res_lossless to Icons.Rounded.HighQuality
        AudioQualityTier.LOSSLESS -> R.string.audio_quality_lossless to Icons.Rounded.GraphicEq
        AudioQualityTier.LOSSY -> R.string.audio_quality_lossy to Icons.Rounded.MusicNote
        AudioQualityTier.UNKNOWN -> R.string.audio_quality_unknown to Icons.Rounded.MusicNote
    }
    val tileShape = MaterialShapes.Cookie9Sided.toShape()
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .background(colors.primaryContainer, tileShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.onPrimaryContainer,
                modifier = Modifier.size(34.dp)
            )
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.headlineSmall,
                fontFamily = RoundedSans,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface
            )
            info.chipLabel()?.let { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AudioInfoRows(info: AudioQualityInfo) {
    val unknown = stringResource(R.string.audio_info_unknown_value)
    val rows = buildList {
        add(stringResource(R.string.audio_info_codec) to (info.codecLabel ?: unknown))
        add(
            stringResource(R.string.audio_info_bitrate) to
                (info.bitrate?.takeIf { it > 0 }?.let(AudioQualityInfo::formatBitrate) ?: unknown)
        )
        add(
            stringResource(R.string.audio_info_sample_rate) to
                (info.sampleRate?.takeIf { it > 0 }?.let(AudioQualityInfo::formatSampleRate) ?: unknown)
        )
        add(
            stringResource(R.string.audio_info_bit_depth) to
                (info.bitDepth?.takeIf { it > 0 }
                    ?.let { stringResource(R.string.audio_info_bit_depth_value, it) } ?: unknown)
        )
        add(
            stringResource(R.string.audio_info_channels) to when (val channels = info.channelCount) {
                null, 0 -> unknown
                1 -> stringResource(R.string.audio_info_channels_mono)
                2 -> stringResource(R.string.audio_info_channels_stereo)
                else -> pluralStringResource(R.plurals.audio_info_channels_count, channels, channels)
            }
        )
    }
    val path = info.filePath?.takeIf { it.isNotBlank() }
    val lastIndex = if (path != null) rows.size else rows.lastIndex

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { index, (label, value) ->
            InfoRow(label = label, value = value, shape = segmentShape(index, lastIndex))
        }
        if (path != null) {
            FilePathRow(path = path, shape = segmentShape(rows.size, lastIndex))
        }
    }
}

private fun segmentShape(index: Int, lastIndex: Int): Shape = when {
    lastIndex == 0 -> SegmentedItemShapeDefaults.SongSingleShape
    index == 0 -> SegmentedItemShapeDefaults.SongTopShape
    index == lastIndex -> SegmentedItemShapeDefaults.SongBottomShape
    else -> SegmentedItemShapeDefaults.MiddleShape
}

@Composable
private fun InfoRow(label: String, value: String, shape: Shape) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = shape, color = colors.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface
            )
        }
    }
}

@Composable
private fun FilePathRow(path: String, shape: Shape) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val copiedMessage = stringResource(R.string.audio_info_path_copied)
    Surface(shape = shape, color = colors.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.audio_info_file),
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurfaceVariant
                )
                Text(
                    text = path,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface
                )
            }
            Spacer(Modifier.width(12.dp))
            FilledTonalIconButton(
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("path", path)))
                        Toast.makeText(context, copiedMessage, Toast.LENGTH_SHORT).show()
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentCopy,
                    contentDescription = stringResource(R.string.audio_info_copy_path)
                )
            }
        }
    }
}
