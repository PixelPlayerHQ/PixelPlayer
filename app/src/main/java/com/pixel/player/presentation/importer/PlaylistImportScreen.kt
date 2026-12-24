package com.pixel.player.presentation.importer

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.components.ExpressiveBackButton
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.SheetTitle
import com.pixel.player.presentation.components.pressMorphClip
import com.pixel.player.presentation.components.rememberModalSheetState
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.navigateSafelyReplacing
import com.pixel.player.presentation.navigation.rememberBackAction
import com.pixel.player.presentation.utils.getSegmentedItemShape
import com.pixel.player.ui.theme.SegmentedRowGap

/** Mime types of the lists the importer reads; many file managers label CSV and M3U loosely. */
private val IMPORT_MIME_TYPES = arrayOf(
    "text/*",
    "text/csv",
    "text/comma-separated-values",
    "application/csv",
    "audio/x-mpegurl",
    "audio/mpegurl",
    "application/x-mpegurl",
    "application/vnd.apple.mpegurl",
    "application/octet-stream",
)

private enum class ImportFilter { ALL, REVIEW, MISSING }

/** Import a playlist from a CSV, M3U or text list, check the matches, then create it. */
@Composable
fun PlaylistImportScreen(
    navController: NavController,
    viewModel: PlaylistImportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val resources = LocalResources.current
    LaunchedEffect(viewModel) {
        viewModel.created.collect { playlistId ->
            Toast.makeText(
                context,
                resources.getString(R.string.import_list_created, viewModel.state.value.name.trim()),
                Toast.LENGTH_SHORT,
            ).show()
            navController.navigateSafelyReplacing(Screen.PlaylistDetail.createRoute(playlistId), Screen.PlaylistImport.route)
        }
    }

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    // Each phase opens at the top of its own content.
    LaunchedEffect(state.phase) { scrollBehavior.state.contentOffset = 0f }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.import_list_title),
                        style = MaterialTheme.typography.titleLargeEmphasized,
                    )
                },
                navigationIcon = {
                    ExpressiveBackButton(
                        onClick = rememberBackAction(navController),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        val bottomInset = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
        Box(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
            when (state.phase) {
                PlaylistImportState.Phase.SOURCE -> ImportSource(
                    error = state.error,
                    bottomInset = bottomInset,
                    onFile = viewModel::importFile,
                    onText = viewModel::importText,
                )
                PlaylistImportState.Phase.MATCHING -> ImportMatching()
                PlaylistImportState.Phase.REVIEW -> ImportReview(state, bottomInset, viewModel)
            }
        }
    }
}

@Composable
private fun ImportSource(
    error: Int?,
    bottomInset: androidx.compose.ui.unit.Dp,
    onFile: (android.net.Uri) -> Unit,
    onText: (String) -> Unit,
) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onFile) }
    var pasted by rememberSaveable { mutableStateOf("") }
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = bottomInset),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.import_list_intro), style = MaterialTheme.typography.bodyLarge)
        Text(
            stringResource(R.string.import_list_formats),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        error?.let {
            Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        FilledTonalButton(
            onClick = { picker.launch(IMPORT_MIME_TYPES) },
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Icon(Icons.Rounded.UploadFile, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text(stringResource(R.string.import_list_choose_file))
        }
        Text(stringResource(R.string.import_list_paste_label), style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
            value = pasted,
            onValueChange = { pasted = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(stringResource(R.string.import_list_paste_hint)) },
            minLines = 6,
            maxLines = 12,
            shape = RoundedCornerShape(20.dp),
        )
        Button(
            onClick = { onText(pasted) },
            shapes = ButtonDefaults.shapes(),
            enabled = pasted.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(stringResource(R.string.import_list_match_action))
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ImportMatching() {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LoadingIndicator()
        Text(stringResource(R.string.import_list_matching), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ImportReview(state: PlaylistImportState, bottomInset: androidx.compose.ui.unit.Dp, viewModel: PlaylistImportViewModel) {
    var filter by rememberSaveable { mutableStateOf(ImportFilter.ALL) }
    var fixing by remember { mutableStateOf<ImportRow?>(null) }
    val shown = remember(state.rows, filter) {
        when (filter) {
            ImportFilter.ALL -> state.rows
            ImportFilter.REVIEW -> state.rows.filter { it.status == ImportRowStatus.REVIEW }
            ImportFilter.MISSING -> state.rows.filter { it.status == ImportRowStatus.MISSING || it.status == ImportRowStatus.SKIPPED }
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomInset + 72.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentedRowGap),
        ) {
            item(key = "header") {
                Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = state.name,
                        onValueChange = viewModel::setName,
                        label = { Text(stringResource(R.string.import_list_name_label)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            pluralStringResource(R.plurals.import_list_summary, state.rows.size, state.songCount, state.rows.size),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::startOver, shapes = ButtonDefaults.shapes()) {
                            Text(stringResource(R.string.import_list_start_over))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ImportFilter.entries.forEach { option ->
                            FilterChip(
                                selected = filter == option,
                                onClick = { filter = option },
                                label = {
                                    Text(
                                        stringResource(
                                            when (option) {
                                                ImportFilter.ALL -> R.string.import_list_filter_all
                                                ImportFilter.REVIEW -> R.string.import_list_filter_review
                                                ImportFilter.MISSING -> R.string.import_list_filter_missing
                                            },
                                        ),
                                    )
                                },
                            )
                        }
                    }
                    state.error?.let {
                        Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            itemsIndexed(shown, key = { _, row -> row.index }, contentType = { _, _ -> "import_row" }) { index, row ->
                ImportRowItem(row, index = index, count = shown.size, onClick = { fixing = row })
            }
        }
        Button(
            onClick = viewModel::create,
            shapes = ButtonDefaults.shapes(),
            enabled = state.songCount > 0 && !state.isCreating,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, bottom = bottomInset)
                .fillMaxWidth()
                .height(56.dp),
        ) {
            Text(pluralStringResource(R.plurals.import_list_create_action, state.songCount, state.songCount))
        }
    }
    fixing?.let { row ->
        FixMatchSheet(
            row = row,
            viewModel = viewModel,
            onDismiss = { fixing = null },
        )
    }
}

@Composable
private fun ImportRowItem(row: ImportRow, index: Int, count: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val (icon, tint) = when (row.status) {
        ImportRowStatus.MATCHED -> Icons.Rounded.CheckCircle to colors.primary
        ImportRowStatus.REVIEW -> Icons.AutoMirrored.Rounded.HelpOutline to colors.tertiary
        ImportRowStatus.MISSING -> Icons.Rounded.ErrorOutline to colors.error
        ImportRowStatus.SKIPPED -> Icons.Rounded.Block to colors.onSurfaceVariant
    }
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = onClick,
        color = colors.surfaceContainer,
        shape = RectangleShape,
        interactionSource = interactionSource,
        modifier = Modifier
            .fillMaxWidth()
            // The first and last row close the group; the rows inside it morph while pressed.
            .clip(getSegmentedItemShape(index, count))
            .pressMorphClip(interactionSource),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(row.entry.source, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val song = row.song
                if (song != null && row.status != ImportRowStatus.SKIPPED) {
                    Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.displayArtist, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                statusLabel(row.status)?.let { label ->
                    Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
                }
            }
            Spacer(Modifier.size(12.dp))
            Icon(icon, contentDescription = statusLabel(row.status), tint = tint)
        }
    }
}

@Composable
private fun statusLabel(status: ImportRowStatus): String? = when (status) {
    ImportRowStatus.MATCHED -> null
    ImportRowStatus.REVIEW -> stringResource(R.string.import_list_status_review)
    ImportRowStatus.MISSING -> stringResource(R.string.import_list_status_missing)
    ImportRowStatus.SKIPPED -> stringResource(R.string.import_list_status_skipped)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FixMatchSheet(row: ImportRow, viewModel: PlaylistImportViewModel, onDismiss: () -> Unit) {
    val sheetState = rememberModalSheetState(skipPartiallyExpanded = true)
    val initialQuery = remember(row.index) { row.entry.title }
    var query by rememberSaveable(row.index) { mutableStateOf(initialQuery) }
    LaunchedEffect(query) { viewModel.search(query) }
    val results by viewModel.searchResults.collectAsStateWithLifecycle()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).imePadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SheetTitle(stringResource(R.string.import_list_fix_title), contentPadding = PaddingValues(0.dp))
            Text(row.entry.source, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (row.song != null && row.status == ImportRowStatus.REVIEW) {
                    Button(onClick = { viewModel.confirm(row.index); onDismiss() }, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(R.string.import_list_confirm_match))
                    }
                }
                OutlinedButton(onClick = { viewModel.skip(row.index); onDismiss() }, shapes = ButtonDefaults.shapes()) {
                    Text(stringResource(R.string.import_list_fix_skip))
                }
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.import_list_fix_search)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
            )
            LazyColumn(Modifier.fillMaxWidth().height(360.dp)) {
                if (results.isEmpty() && query.isNotBlank()) {
                    item {
                        Text(
                            stringResource(R.string.import_list_fix_no_results),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                }
                items(results, key = { it.id }, contentType = { "import_match" }) { song ->
                    SearchResultRow(song) {
                        viewModel.replace(row.index, song)
                        onDismiss()
                    }
                    HorizontalDivider()
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(song: Song, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
    ) {
        Text(song.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            listOf(song.displayArtist, song.album).filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

