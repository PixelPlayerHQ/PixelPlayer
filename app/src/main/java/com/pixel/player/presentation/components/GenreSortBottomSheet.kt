package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.pixel.player.R
import com.pixel.player.presentation.components.subcomps.TightWrapText
import com.pixel.player.presentation.viewmodel.SortOption

private val ShuffleButtonHeight = 56.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GenreSortBottomSheet(
    onDismiss: () -> Unit,
    currentSort: SortOption,
    onSortSelected: (SortOption) -> Unit,
    onShuffle: () -> Unit,
    headerContent: (@Composable (SheetCloser) -> Unit)? = null
) {
    val sheetState = rememberModalSheetState(
        skipPartiallyExpanded = true
    )
    val sheetCloser = rememberSheetCloser(sheetState, onDismiss)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 48.dp)
        ) {
            SheetTitle(
                text = stringResource(R.string.presentation_batch_g_genre_sort_title),
                contentPadding = PaddingValues(bottom = 16.dp)
            )

            Button(
                onClick = { sheetCloser.close(onShuffle) },
                shapes = ButtonDefaults.shapesFor(ShuffleButtonHeight),
                modifier = Modifier.fillMaxWidth().heightIn(min = ShuffleButtonHeight)
            ) {
                Icon(Icons.Rounded.Shuffle, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                TightWrapText(
                    text = stringResource(R.string.presentation_batch_g_genre_sort_shuffle),
                    modifier = Modifier.padding(end = 4.dp),
                    style = MaterialTheme.typography.titleMediumEmphasized,
                    overflow = TextOverflow.Ellipsis,
                    maxLines = 2,
                    lineHeight = 22.sp,
                )
            }
            
            if (headerContent != null) {
                Spacer(modifier = Modifier.height(16.dp))
                headerContent(sheetCloser)
            }
            
            Spacer(modifier = Modifier.height(16.dp))

            SheetSectionLabel(stringResource(R.string.presentation_batch_g_genre_sort_by))

            SegmentedActionGroup {
                GenreSortRow(
                    text = stringResource(R.string.presentation_batch_g_genre_sort_artist),
                    icon = Icons.Rounded.Person,
                    isSelected = currentSort == SortOption.ARTIST,
                    onClick = { sheetCloser.close { onSortSelected(SortOption.ARTIST) } }
                )
                GenreSortRow(
                    text = stringResource(R.string.presentation_batch_g_genre_sort_album),
                    icon = Icons.Rounded.Album,
                    isSelected = currentSort == SortOption.ALBUM,
                    onClick = { sheetCloser.close { onSortSelected(SortOption.ALBUM) } }
                )
                GenreSortRow(
                    text = stringResource(R.string.presentation_batch_g_genre_sort_title_opt),
                    icon = Icons.Rounded.SortByAlpha,
                    isSelected = currentSort == SortOption.TITLE,
                    onClick = { sheetCloser.close { onSortSelected(SortOption.TITLE) } }
                )
            }
        }
    }
}

@Composable
private fun GenreSortRow(
    text: String,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    SegmentedActionItem(
        label = text,
        icon = rememberVectorPainter(icon),
        onClick = onClick,
        containerColor = if (isSelected) colorScheme.secondaryContainer else colorScheme.surfaceContainerHigh,
        contentColor = if (isSelected) colorScheme.onSecondaryContainer else colorScheme.onSurface,
        iconTint = if (isSelected) colorScheme.onSecondaryContainer else colorScheme.onSurfaceVariant,
        trailingContent = if (isSelected) {
            {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.presentation_batch_g_cd_selected)
                )
            }
        } else {
            null
        }
    )
}
