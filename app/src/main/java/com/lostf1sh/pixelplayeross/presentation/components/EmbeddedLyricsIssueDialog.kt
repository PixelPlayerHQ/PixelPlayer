package com.lostf1sh.pixelplayeross.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.EmbeddedLyricsIssue
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans
import com.lostf1sh.pixelplayeross.utils.EmbeddedLyricsIssueKind
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/**
 * One-time question shown when a song's embedded lyrics exist but cannot be read: look for them
 * online instead, or stay offline. The answer is remembered by the caller; dismissing it is not
 * an answer.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EmbeddedLyricsIssueDialog(
    issue: EmbeddedLyricsIssue,
    onUseOnline: () -> Unit,
    onKeepEmbedded: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cardShape = AbsoluteSmoothCornerShape(30.dp, 60)
    val actionShape = AbsoluteSmoothCornerShape(18.dp, 60)
    val chipShape = AbsoluteSmoothCornerShape(12.dp, 60)
    val isCorrupted = issue.kind == EmbeddedLyricsIssueKind.CORRUPTED

    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = cardShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 8.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        brush = Brush.verticalGradient(
                            listOf(
                                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.42f),
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.18f),
                                MaterialTheme.colorScheme.surfaceContainerHigh,
                            ),
                        ),
                    )
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.rounded_lyrics_24),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier
                                .padding(10.dp)
                                .size(26.dp),
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Text(
                        text = stringResource(R.string.lyrics_embedded_issue_title),
                        fontFamily = RoundedSans,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                    )
                }

                Text(
                    text = if (isCorrupted) {
                        stringResource(R.string.lyrics_embedded_issue_body_corrupted)
                    } else {
                        stringResource(R.string.lyrics_embedded_issue_body_format, issue.formatLabel)
                    },
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isCorrupted) {
                        DetailChip(
                            text = stringResource(R.string.lyrics_embedded_issue_detail_damaged),
                            shape = chipShape,
                        )
                    }
                    DetailChip(
                        text = stringResource(R.string.lyrics_embedded_issue_detail_tag, issue.tagKey),
                        shape = chipShape,
                    )
                    issue.fileExtension?.let { extension ->
                        DetailChip(
                            text = stringResource(R.string.lyrics_embedded_issue_detail_file, extension),
                            shape = chipShape,
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.lyrics_embedded_issue_question),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )

                Text(
                    text = stringResource(R.string.lyrics_embedded_issue_remember),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onUseOnline,
                        shape = actionShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_embedded_issue_use_online),
                            textAlign = TextAlign.Center,
                        )
                    }

                    FilledTonalButton(
                        onClick = onKeepEmbedded,
                        shape = actionShape,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_embedded_issue_keep_embedded),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailChip(
    text: String,
    shape: Shape,
) {
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}
