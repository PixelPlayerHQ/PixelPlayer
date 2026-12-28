package com.pixel.player.presentation.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.*
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.R
import java.net.URLEncoder
import timber.log.Timber
import com.pixel.player.data.model.Song
import com.pixel.player.presentation.utils.openLink
import com.pixel.player.presentation.utils.rememberPickerLauncher
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.ui.theme.appCornerShape
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.StaleCacheFiles
import com.pixel.player.utils.deleteDocumentQuietly
import com.pixel.player.utils.openReplacingOutputStream
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.geometry.Offset
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.focusModifier
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.graphicsLayer
import androidx.media3.common.Player
import com.pixel.player.data.media.AudioMetadataArtwork
import com.pixel.player.data.media.AudioMetadataReader
import com.pixel.player.data.media.CoverArtUpdate
import com.pixel.player.data.media.CustomMetadataField
import com.pixel.player.data.media.InvalidTagsException
import com.pixel.player.data.media.MetadataCleanupSuggestion
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.data.media.SongTagForm
import com.pixel.player.data.media.buildCustomMetadataChanges
import java.io.File
import java.util.UUID
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow

@Composable
fun EditSongSheet(
    visible: Boolean,
    song: Song,
    onDismiss: () -> Unit,
    onSave: (SongTagChanges) -> Unit,
    // Prefills the cleaned-up title, artist and album; the user reviews them and saves.
    suggestion: MetadataCleanupSuggestion? = null,
) {
    // The export host lives outside the editor dialog: if Android recreates the activity while the
    // document picker is open, the staged artwork (its cache path kept in saved state) and the
    // result callback are registered again here instead of vanishing with the dialog.
    val context = LocalContext.current
    val exportScope = rememberCoroutineScope()
    var pendingCoverExportPath by rememberSaveable { mutableStateOf<String?>(null) }
    var isExportingCoverArt by remember { mutableStateOf(false) }
    val exportCoverArtLauncher = rememberLauncherForActivityResult(CreateImageDocument()) { uri ->
        val stagedPath = pendingCoverExportPath ?: run {
            isExportingCoverArt = false
            return@rememberLauncherForActivityResult
        }
        pendingCoverExportPath = null
        exportScope.launch {
            val saved = withContext(Dispatchers.IO) {
                val staged = File(stagedPath)
                try {
                    if (uri == null) {
                        false
                    } else {
                        val wrote = runCatching {
                            context.contentResolver.openReplacingOutputStream(uri).use { output ->
                                staged.inputStream().use { input -> input.copyTo(output) }
                            }
                        }.onFailure { Timber.w(it, "Cover art export failed") }.isSuccess
                        if (!wrote) deleteDocumentQuietly(context, uri)
                        wrote
                    }
                } finally {
                    staged.delete()
                }
            }
            isExportingCoverArt = false
            if (uri != null) {
                Toast.makeText(
                    context,
                    if (saved) R.string.edit_song_cover_art_exported else R.string.edit_song_cover_art_export_failed,
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
    fun startCoverExport(artwork: AudioMetadataArtwork, baseName: String) {
        if (isExportingCoverArt) return
        isExportingCoverArt = true
        exportScope.launch {
            val staged = withContext(Dispatchers.IO) {
                runCatching {
                    File(context.cacheDir, "${StaleCacheFiles.PENDING_COVER_EXPORT_PREFIX}${UUID.randomUUID()}")
                        .apply { writeBytes(artwork.bytes) }
                }.onFailure { Timber.w(it, "Could not stage cover art for export") }.getOrNull()
            }
            if (staged == null) {
                isExportingCoverArt = false
                Toast.makeText(context, R.string.edit_song_cover_art_export_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }
            pendingCoverExportPath = staged.absolutePath
            val mimeType = artwork.mimeType ?: "image/*"
            val extension = artwork.mimeType?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            val fileName = if (extension != null) "$baseName.$extension" else baseName
            try {
                exportCoverArtLauncher.launch(ImageDocumentRequest(fileName, mimeType))
            } catch (t: Throwable) {
                Timber.w(t, "Could not launch cover art export picker")
                pendingCoverExportPath = null
                withContext(Dispatchers.IO) { staged.delete() }
                isExportingCoverArt = false
                Toast.makeText(context, R.string.edit_song_cover_art_export_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    MetadataEditorDialog(visible, onDismiss) {
        EditSongContent(
            song = song,
            draft = rememberSongEditDraft(song, suggestion),
            onDismiss = onDismiss,
            onSave = onSave,
            onExportCoverArt = ::startCoverExport
        )
    }
}

/** The title of the tag editors, on the one line a top bar has room for. */
internal val EditorTitleAutoSize =
    TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 36.sp, stepSize = 1.sp)

private val INVALID_FILE_NAME_CHARS = Regex("[\\\\/:*?\"<>|]")

/** Where the card with the custom fields is in the editor's list, after the cover and the title. */
private const val CUSTOM_METADATA_ITEM_INDEX = 2

private data class ImageDocumentRequest(val fileName: String, val mimeType: String)

/** [ActivityResultContracts.CreateDocument] with the MIME type chosen per launch instead of per launcher. */
private class CreateImageDocument : ActivityResultContract<ImageDocumentRequest, Uri?>() {
    override fun createIntent(context: Context, input: ImageDocumentRequest): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.mimeType)
            .putExtra(Intent.EXTRA_TITLE, input.fileName)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        intent?.takeIf { resultCode == Activity.RESULT_OK }?.data
}

@Composable
private fun EditSongContent(
    song: Song,
    draft: SongEditDraft,
    onDismiss: () -> Unit,
    onSave: (SongTagChanges) -> Unit,
    onExportCoverArt: (AudioMetadataArtwork, String) -> Unit,
) {
    var original by draft::original
    var form by draft::form
    var isReadingTags by draft::isReadingTags
    var metadataWasRead by draft::metadataWasRead
    var originalRating by draft::originalRating
    var rating by draft::rating
    var originalCustomFields by draft::originalCustomFields
    var customFields by draft::customFields
    var customMetadataError by remember(draft) { mutableStateOf<String?>(null) }
    var coverArtPreview by draft::coverArtPreview
    var editedCoverArt by draft::editedCoverArt
    var isCoverArtDeleted by draft::isCoverArtDeleted
    var showCoverArtCropper by remember { mutableStateOf(false) }
    var showCoverArtViewer by remember { mutableStateOf(false) }
    var pendingCoverArtUri by remember { mutableStateOf<Uri?>(null) }

    var showInfoDialog by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val exportScope = rememberCoroutineScope()
    fun exportCoverArt() {
        exportScope.launch {
            // A pending edit exports the edited picture; otherwise the original file's cover.
            val artwork = editedCoverArt?.bytes?.takeIf { it.isNotEmpty() }
                ?.let { AudioMetadataArtwork(it, editedCoverArt?.mimeType) }
                ?: withContext(Dispatchers.IO) { AlbumArtUtils.readOriginalAlbumArt(context, song.path) }
            if (artwork == null || artwork.bytes.isEmpty()) {
                Toast.makeText(context, R.string.edit_song_no_cover_art_to_export, Toast.LENGTH_SHORT).show()
                return@launch
            }
            val baseName = listOf(form.album, form.title)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" - ")
                .replace(INVALID_FILE_NAME_CHARS, "_")
                .ifBlank { "cover" }
            onExportCoverArt(artwork, baseName)
        }
    }
    val pickCoverArtLauncher = rememberPickerLauncher(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            pendingCoverArtUri = uri
            showCoverArtCropper = true
        }
    }

    // Not keyed on the whole song: its lyrics or modification date can change while the user types.
    LaunchedEffect(draft) {
        if (!isReadingTags) return@LaunchedEffect

        val fileTags = if (song.path.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                File(song.path).takeIf { it.exists() }?.let { file ->
                    AudioMetadataReader.read(file, readArtwork = false, readCustomMetadata = true)
                }
            }
        }
        if (fileTags != null) {
            val fromFile = SongTagForm.of(song, fileTags)
            form = form.rebased(original, fromFile)
            original = fromFile
            metadataWasRead = true
            if (rating == null) rating = fileTags.rating
            originalRating = fileTags.rating
            customFields = fileTags.customFields + customFields
            originalCustomFields = fileTags.customFields
        }
        // Without the file's tags, saving would not know which fields the user changed.
        isReadingTags = false
    }

    // Lyrics that a search finds after the editor opened go into a field the user has not touched.
    LaunchedEffect(song.lyrics, isReadingTags) {
        val lyrics = song.lyrics
        if (isReadingTags || lyrics.isNullOrBlank() || lyrics == original.lyrics) return@LaunchedEffect
        val withLyrics = original.copy(lyrics = lyrics)
        form = form.rebased(original, withLyrics)
        original = withLyrics
    }

    if (showCoverArtViewer) {
        CoverArtViewer(
            loadCover = {
                coverArtPreview ?: withContext(Dispatchers.IO) {
                    AlbumArtUtils.readOriginalAlbumArt(context, song.path)?.let { decodeCoverForViewer(it.bytes) }
                }
            },
            onSave = ::exportCoverArt,
            onDismiss = { showCoverArtViewer = false }
        )
    }
    if (showCoverArtCropper && pendingCoverArtUri != null) {
        CoverArtCropperDialog(
            sourceUri = pendingCoverArtUri!!,
            onDismiss = {
                showCoverArtCropper = false
                pendingCoverArtUri = null
            },
            onConfirm = { result ->
                coverArtPreview = result.preview
                editedCoverArt = result.update
                isCoverArtDeleted = false
                showCoverArtCropper = false
                pendingCoverArtUri = null
            }
        )
    }

    val textFieldColors = TextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent,
    )

    val textFieldShape = appCornerShape(10.dp)

    val listState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    val scrollBehavior = FloatingToolbarDefaults.exitAlwaysScrollBehavior(
        exitDirection = FloatingToolbarExitDirection.Bottom
    )

    if (showInfoDialog) {
        AppAlertDialog(
            onDismissRequest = { showInfoDialog = false },
            icon = { Icon(Icons.Rounded.Info, contentDescription = stringResource(R.string.cd_info_icon)) },
            title = { Text(stringResource(R.string.edit_song_info_dialog_title)) },
            text = { Text(stringResource(R.string.edit_song_info_dialog_body)) },
            confirmButton = {
                TextButton(onClick = { showInfoDialog = false }) {
                    Text(stringResource(R.string.edit_song_got_it), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        modifier = Modifier.padding(start = 10.dp),
                        text = stringResource(R.string.edit_song_toolbar_title),
                        fontFamily = RoundedSans,
                        style = MaterialTheme.typography.displaySmall,
                        autoSize = EditorTitleAutoSize,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    FilledTonalIconButton(
                        modifier = Modifier.padding(end = 10.dp),
                        onClick = { showInfoDialog = true },
                        shape = CircleShape
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = stringResource(R.string.cd_show_metadata_info))
                    }
                }
            )
        },
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.statusBars
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                )
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    top = innerPadding.calculateTopPadding() + 8.dp,
                    bottom = 8.dp,
                    start = 16.dp,
                    end = 16.dp
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                CoverArtEditorCard(
                    modifier = Modifier.fillMaxWidth(),
                    albumArtUri = song.albumArtUriString,
                    preview = coverArtPreview,
                    isDeleted = isCoverArtDeleted,
                    onPickNewArt = {
                        pickCoverArtLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onDelete = {
                        coverArtPreview = null
                        isCoverArtDeleted = true
                        editedCoverArt = CoverArtUpdate(isDeletion = true)
                    },
                    onReset = {
                        coverArtPreview = null
                        editedCoverArt = null
                        isCoverArtDeleted = false
                    },
                    onView = { showCoverArtViewer = true },
                    onExport = ::exportCoverArt
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        modifier = Modifier.padding(start = 4.dp),
                        text = stringResource(R.string.song_field_title),
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = form.title,
                        shape = textFieldShape,
                        colors = textFieldColors,
                        onValueChange = { form = form.copy(title = it) },
                        placeholder = { Text(stringResource(R.string.song_field_title)) },
                        leadingIcon = { Icon(Icons.Rounded.MusicNote, tint = MaterialTheme.colorScheme.tertiary, contentDescription = stringResource(R.string.cd_song_title_icon)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }

            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.edit_song_custom_metadata_heading),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(R.string.edit_song_custom_metadata_description),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        // At the top of the card, which Save scrolls to when a field is not valid.
                        customMetadataError?.let { error ->
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        Text(
                            text = stringResource(R.string.edit_song_rating),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = rating == null,
                                onClick = {
                                    rating = null
                                    customMetadataError = null
                                },
                                label = { Text(stringResource(R.string.edit_song_rating_not_set)) }
                            )
                            (0..5).forEach { value ->
                                FilterChip(
                                    selected = rating == value,
                                    onClick = {
                                        rating = value
                                        customMetadataError = null
                                    },
                                    label = { Text(value.toString()) }
                                )
                            }
                        }

                        HorizontalDivider()

                        customFields.forEachIndexed { index, field ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedTextField(
                                        value = field.key,
                                        onValueChange = { updatedKey ->
                                            customFields = customFields.toMutableList().also { fields ->
                                                fields[index] = field.copy(key = updatedKey)
                                            }
                                            customMetadataError = null
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(stringResource(R.string.edit_song_custom_field_name)) },
                                        singleLine = true,
                                        shape = textFieldShape,
                                        colors = textFieldColors
                                    )
                                    OutlinedTextField(
                                        value = field.value,
                                        onValueChange = { updatedValue ->
                                            customFields = customFields.toMutableList().also { fields ->
                                                fields[index] = field.copy(value = updatedValue)
                                            }
                                            customMetadataError = null
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(stringResource(R.string.edit_song_custom_field_value)) },
                                        singleLine = true,
                                        shape = textFieldShape,
                                        colors = textFieldColors
                                    )
                                    TextButton(
                                        onClick = {
                                            customFields = customFields.toMutableList().also { fields ->
                                                fields.removeAt(index)
                                            }
                                            customMetadataError = null
                                        },
                                        modifier = Modifier.align(Alignment.End)
                                    ) {
                                        Icon(
                                            Icons.Rounded.Delete,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.edit_song_remove_custom_field))
                                    }
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                customFields = customFields + CustomMetadataField("", "")
                                customMetadataError = null
                            },
                            enabled = customFields.size < 24,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.edit_song_add_custom_field))
                        }

                        Text(
                            text = stringResource(R.string.edit_song_custom_metadata_formats),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        modifier = Modifier.padding(start = 4.dp),
                        text = stringResource(R.string.song_field_artist),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = form.artist,
                        colors = textFieldColors,
                        shape = textFieldShape,
                        onValueChange = { form = form.copy(artist = it) },
                        placeholder = { Text(stringResource(R.string.song_field_artist)) },
                        leadingIcon = { Icon(Icons.Rounded.Person, tint = MaterialTheme.colorScheme.primary, contentDescription = stringResource(R.string.song_field_artist)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        modifier = Modifier.padding(start = 4.dp),
                        text = stringResource(R.string.song_field_album),
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = form.album,
                        colors = textFieldColors,
                        shape = textFieldShape,
                        onValueChange = { form = form.copy(album = it) },
                        placeholder = { Text(stringResource(R.string.song_field_album)) },
                        leadingIcon = { Icon(Icons.Rounded.Album, tint = MaterialTheme.colorScheme.tertiary, contentDescription = stringResource(R.string.song_field_album)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        modifier = Modifier.padding(start = 4.dp),
                        text = stringResource(R.string.song_field_album_artist),
                        color = MaterialTheme.colorScheme.secondary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = form.albumArtist,
                        colors = textFieldColors,
                        shape = textFieldShape,
                        onValueChange = { form = form.copy(albumArtist = it) },
                        placeholder = { Text(stringResource(R.string.song_field_album_artist)) },
                        leadingIcon = { Icon(Icons.Rounded.Person, tint = MaterialTheme.colorScheme.secondary, contentDescription = stringResource(R.string.song_field_album_artist)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        modifier = Modifier.padding(start = 4.dp),
                        text = stringResource(R.string.song_field_genre),
                        color = MaterialTheme.colorScheme.secondary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = form.genre,
                        colors = textFieldColors,
                        shape = textFieldShape,
                        onValueChange = { form = form.copy(genre = it) },
                        placeholder = { Text(stringResource(R.string.song_field_genre)) },
                        leadingIcon = { Icon(Icons.Rounded.Category, tint = MaterialTheme.colorScheme.secondary, contentDescription = stringResource(R.string.song_field_genre)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        modifier = Modifier.padding(start = 4.dp),
                        text = stringResource(R.string.song_field_composer),
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = form.composer,
                        colors = textFieldColors,
                        shape = textFieldShape,
                        onValueChange = { form = form.copy(composer = it) },
                        placeholder = { Text(stringResource(R.string.song_field_composer)) },
                        leadingIcon = { Icon(Icons.Rounded.MusicNote, tint = MaterialTheme.colorScheme.tertiary, contentDescription = stringResource(R.string.song_field_composer)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        modifier = Modifier.padding(start = 4.dp),
                        text = stringResource(R.string.song_field_track_number),
                        color = MaterialTheme.colorScheme.secondary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = form.trackNumber,
                        shape = textFieldShape,
                        colors = textFieldColors,
                        onValueChange = { form = form.copy(trackNumber = it) },
                        placeholder = { Text(stringResource(R.string.song_field_track_number)) },
                        leadingIcon = { Icon(Icons.Rounded.FormatListNumbered, tint = MaterialTheme.colorScheme.secondary, contentDescription = stringResource(R.string.cd_track_number_icon)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        modifier = Modifier.padding(start = 4.dp),
                        text = stringResource(R.string.song_field_disc_number),
                        color = MaterialTheme.colorScheme.secondary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = form.discNumber,
                        shape = textFieldShape,
                        colors = textFieldColors,
                        onValueChange = { form = form.copy(discNumber = it) },
                        placeholder = { Text(stringResource(R.string.song_field_disc_number)) },
                        leadingIcon = { Icon(Icons.Rounded.FormatListNumbered, tint = MaterialTheme.colorScheme.secondary, contentDescription = stringResource(R.string.cd_disc_number_icon)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        modifier = Modifier.padding(start = 4.dp),
                        text = stringResource(R.string.song_field_replaygain_track_db),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = form.replayGainTrackGainDb,
                        shape = textFieldShape,
                        colors = textFieldColors,
                        onValueChange = { form = form.copy(replayGainTrackGainDb = it) },
                        placeholder = { Text(stringResource(R.string.song_field_replaygain_track_db)) },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.RepeatOne,
                                tint = MaterialTheme.colorScheme.primary,
                                contentDescription = stringResource(R.string.cd_replaygain_track)
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        // Number keyboards of some vendors have no minus key.
                        singleLine = true
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        modifier = Modifier.padding(start = 4.dp),
                        text = stringResource(R.string.song_field_replaygain_album_db),
                        color = MaterialTheme.colorScheme.tertiary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    OutlinedTextField(
                        value = form.replayGainAlbumGainDb,
                        shape = textFieldShape,
                        colors = textFieldColors,
                        onValueChange = { form = form.copy(replayGainAlbumGainDb = it) },
                        placeholder = { Text(stringResource(R.string.song_field_replaygain_album_db)) },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.Repeat,
                                tint = MaterialTheme.colorScheme.tertiary,
                                contentDescription = stringResource(R.string.cd_replaygain_album)
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        modifier = Modifier.padding(start = 4.dp),
                        text = stringResource(R.string.lyrics),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = form.lyrics,
                            colors = textFieldColors,
                            shape = textFieldShape,
                            onValueChange = { form = form.copy(lyrics = it) },
                            placeholder = { Text(stringResource(R.string.lyrics)) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Notes, tint = MaterialTheme.colorScheme.primary, contentDescription = stringResource(R.string.lyrics)) },
                            modifier = Modifier
                                .weight(1f)
                                .height(150.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        FilledTonalIconButton(
                            onClick = {
                                val encodedTitle = URLEncoder.encode(form.title, "UTF-8")
                                val encodedArtist = URLEncoder.encode(form.artist, "UTF-8")
                                context.openLink("https://lrclib.net/search/$encodedTitle%20$encodedArtist")
                            },
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.rounded_search_24),
                                contentDescription = stringResource(R.string.cd_search_lyrics_lrclib)
                            )
                        }
                    }
                }
            }
        }

            HorizontalFloatingToolbar(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 8.dp, bottom = 24.dp),
                expandedShadowElevation = 0.dp,
                colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                    toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                expanded = true,
                scrollBehavior = scrollBehavior,
                content = {
                    FilledTonalButton(
                        onClick = onDismiss,
                        modifier = Modifier.height(48.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    ) {
                        Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(
                        modifier = Modifier.width(8.dp)
                    )
                    Button(
                        onClick = {
                            buildCustomMetadataChanges(
                                metadataWasRead = metadataWasRead,
                                originalRating = originalRating,
                                editedRating = rating,
                                originalFields = originalCustomFields,
                                editedFields = customFields
                            ).onSuccess { customMetadataChanges ->
                                customMetadataError = null
                                onSave(
                                    form.changesFrom(original)
                                        .copy(coverArt = editedCoverArt, customMetadata = customMetadataChanges)
                                )
                            }.onFailure { error ->
                                val message = (error as? InvalidTagsException)?.text(context)
                                    ?: context.getString(R.string.edit_song_custom_metadata_invalid)
                                customMetadataError = message
                                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                scrollScope.launch { listState.animateScrollToItem(CUSTOM_METADATA_ITEM_INDEX) }
                            }
                        },
                        enabled = !isReadingTags,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            )

        }
    }
}

@Composable
private fun CoverArtEditorCard(
    modifier: Modifier = Modifier,
    albumArtUri: String?,
    preview: ImageBitmap?,
    isDeleted: Boolean,
    onPickNewArt: () -> Unit,
    onDelete: () -> Unit,
    onReset: () -> Unit,
    onView: () -> Unit,
    onExport: () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = appCornerShape(12.dp),
        tonalElevation = 6.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stringResource(R.string.edit_song_cover_art_heading),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )

            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val cropSize = minOf(maxWidth, 220.dp)
                Box(
                    modifier = Modifier
                        .size(cropSize)
                        .clip(RoundedCornerShape(22.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .clickable(
                            enabled = !isDeleted && (preview != null || albumArtUri != null),
                            onClickLabel = stringResource(R.string.edit_song_view_cover_art),
                            role = Role.Button,
                            onClick = onView
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isDeleted -> {
                            Icon(
                                painter = painterResource(id = R.drawable.rounded_music_note_24),
                                contentDescription = null,
                                modifier = Modifier.size(72.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        preview != null -> {
                            Image(
                                bitmap = preview,
                                contentDescription = stringResource(R.string.cd_cover_art_preview),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }

                        albumArtUri != null -> {
                            SmartImage(
                                model = albumArtUri,
                                contentDescription = stringResource(R.string.cd_current_song_cover_art),
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                targetSize = coil.size.Size(512, 512),
                                placeholderResId = R.drawable.rounded_music_note_24,
                                // Songs without embedded art can still carry a stale MediaStore
                                // album-art URI. Show the same neutral note as the other no-art
                                // branches instead of an error icon when it fails to load.
                                errorResId = R.drawable.rounded_music_note_24
                            )
                        }

                        else -> {
                            Icon(
                                painter = painterResource(id = R.drawable.rounded_music_note_24),
                                contentDescription = null,
                                modifier = Modifier.size(72.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.25f),
                                    )
                                )
                            )
                    )
                }
            }

            Text(
                text = stringResource(R.string.edit_song_cover_art_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)
            ) {
                FilledTonalButton(onClick = onPickNewArt) {
                    Icon(Icons.Rounded.Image, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.edit_song_change_cover_art), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                if (!isDeleted && (preview != null || albumArtUri != null)) {
                    FilledTonalButton(onClick = onExport) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.edit_song_export_cover_art), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                if (preview != null || isDeleted) {
                    TextButton(onClick = onReset) {
                        Icon(Icons.Rounded.Restore, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.action_reset), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else if (albumArtUri != null) {
                    FilledTonalButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.edit_song_delete_cover_art), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@androidx.compose.runtime.Immutable
data class CoverArtCropResult(
    val preview: ImageBitmap,
    val update: CoverArtUpdate,
)

@OptIn(ExperimentalComposeUiApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CoverArtCropperDialog(
    sourceUri: Uri,
    onDismiss: () -> Unit,
    onConfirm: (CoverArtCropResult) -> Unit,
) {
    val context = LocalContext.current
    val dialogScope = rememberCoroutineScope()
    var loadedBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var containerSize by remember { mutableStateOf(0f) }

    LaunchedEffect(sourceUri) {
        isLoading = true
        loadError = null
        val bitmap = withContext(Dispatchers.IO) { decodeBitmapFromUri(context, sourceUri) }
        if (bitmap != null) {
            loadedBitmap = bitmap.asImageBitmap()
        } else {
            loadError = context.getString(R.string.edit_song_unable_to_load_image)
        }
        isLoading = false
        scale = 1f
        offset = Offset.Zero
    }

    LaunchedEffect(containerSize, scale, loadedBitmap) {
        loadedBitmap?.let { bitmap ->
            offset = clampOffset(offset, scale, containerSize, bitmap.width, bitmap.height)
        }
    }

    val transformableState = rememberTransformableState { zoomChange, panChange, _ ->
        val newScale = (scale * zoomChange).coerceIn(1f, 4f)
        scale = newScale
        loadedBitmap?.let { bitmap ->
            offset = clampOffset(offset + panChange, newScale, containerSize, bitmap.width, bitmap.height)
        }
    }

    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val cropBackground = MaterialTheme.colorScheme.surface

    BasicAlertDialog(
        onDismissRequest = {
            if (!isSaving) onDismiss()
        }
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            tonalElevation = 6.dp,
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            val title = @Composable {
                Text(
                    text = stringResource(R.string.edit_song_crop_dialog_title),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center
                )
            }
            val cropArea = @Composable { modifier: Modifier ->
                BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
                    val cropSide = minOf(maxWidth, maxHeight, 320.dp)
                    val density = LocalDensity.current
                    // The frame is as large as what is left inside of its padding.
                    val cropSidePx = remember(cropSide, density) {
                        with(density) { (cropSide - CropFramePadding * 2).toPx() }
                    }

                    LaunchedEffect(cropSidePx) {
                        containerSize = cropSidePx
                    }

                    Box(
                        modifier = Modifier
                            .size(cropSide)
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(32.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(CropFramePadding)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(28.dp))
                                .background(MaterialTheme.colorScheme.surfaceDim)
                                .clipToBounds()
                        ) {
                            when {
                                isLoading -> {
                                    LoadingIndicator(modifier = Modifier.align(Alignment.Center))
                                }

                                loadError != null -> {
                                    Text(
                                        text = loadError!!,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier
                                            .align(Alignment.Center)
                                            .padding(16.dp),
                                        textAlign = TextAlign.Center
                                    )
                                }

                                 loadedBitmap != null -> {
                                    val bitmap = loadedBitmap!!
                                    val baseScale = maxOf(containerSize / bitmap.width, containerSize / bitmap.height)
                                    val displayWidth = with(LocalDensity.current) { (bitmap.width * baseScale).toDp() }
                                    val displayHeight = with(LocalDensity.current) { (bitmap.height * baseScale).toDp() }

                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(RoundedCornerShape(28.dp))
                                            .background(cropBackground)
                                            .clipToBounds()
                                            .transformable(transformableState),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Image(
                                            bitmap = bitmap,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .requiredSize(displayWidth, displayHeight)
                                                .graphicsLayer {
                                                    scaleX = scale
                                                    scaleY = scale
                                                    translationX = offset.x
                                                    translationY = offset.y
                                                }
                                        )
                                    }

                                    Canvas(modifier = Modifier.matchParentSize()) {
                                        val step = size.width / 3f
                                        for (index in 1 until 3) {
                                            val lineOffset = step * index
                                            drawLine(
                                                color = gridColor,
                                                start = Offset(lineOffset, 0f),
                                                end = Offset(lineOffset, size.height),
                                                strokeWidth = 2f
                                            )
                                            drawLine(
                                                color = gridColor,
                                                start = Offset(0f, lineOffset),
                                                end = Offset(size.width, lineOffset),
                                                strokeWidth = 2f
                                            )
                                        }
                                        drawRect(color = gridColor, style = Stroke(width = 3f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val hintAndActions = @Composable {
                Text(
                    text = stringResource(R.string.edit_song_crop_dialog_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)
                ) {
                    TextButton(
                        enabled = !isSaving,
                        onClick = onDismiss
                    ) {
                        Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    val canConfirm = !isLoading && loadError == null && loadedBitmap != null
                    Button(
                        enabled = canConfirm && !isSaving,
                        onClick = {
                            val source = loadedBitmap ?: return@Button
                            val square = visibleSquare(source.width, source.height, containerSize, scale, offset)
                            dialogScope.launch {
                                isSaving = true
                                val result = withContext(Dispatchers.Default) {
                                    runCatching {
                                        val cover = cropToSquare(source.asAndroidBitmap(), square, cropBackground.toArgb())
                                        CoverArtCropResult(
                                            preview = cover.asImageBitmap(),
                                            update = CoverArtUpdate(cover.toJpeg(), COVER_ART_MIME_TYPE)
                                        )
                                    }.onFailure { Timber.e(it, "Could not crop the cover") }.getOrNull()
                                }
                                isSaving = false
                                if (result != null) {
                                    onConfirm(result)
                                } else {
                                    loadError = context.getString(R.string.edit_song_unable_to_load_image)
                                }
                            }
                        }
                    ) {
                        if (isSaving) {
                            LoadingIndicator(
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(stringResource(R.string.edit_song_apply_cover_art))
                    }
                }
            }

            // In a short window, such as a phone in landscape, the frame would take the buttons' place.
            if (LocalConfiguration.current.screenHeightDp < 480) {
                Row(
                    modifier = Modifier.padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    cropArea(Modifier.weight(1f))
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        title()
                        hintAndActions()
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .widthIn(max = 420.dp)
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    title()
                    cropArea(
                        Modifier
                            .weight(1f, fill = false)
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                    )
                    hintAndActions()
                }
            }
        }
    }
}

private const val COVER_ART_MIME_TYPE = "image/jpeg"
private val CropFramePadding = 12.dp

private fun clampOffset(
    offset: Offset,
    scale: Float,
    containerSize: Float,
    bitmapWidth: Int,
    bitmapHeight: Int
): Offset {
    if (containerSize <= 0f || bitmapWidth <= 0 || bitmapHeight <= 0) return Offset.Zero

    val baseScale = maxOf(containerSize / bitmapWidth, containerSize / bitmapHeight)
    val totalScale = baseScale * scale

    val scaledWidth = bitmapWidth * totalScale
    val scaledHeight = bitmapHeight * totalScale

    val maxX = maxOf(0f, (scaledWidth - containerSize) / 2f)
    val maxY = maxOf(0f, (scaledHeight - containerSize) / 2f)

    return Offset(
        x = offset.x.coerceIn(-maxX, maxX),
        y = offset.y.coerceIn(-maxY, maxY)
    )
}

private fun decodeBitmapFromUri(context: Context, uri: Uri): Bitmap? {
    return try {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val maxDimension = 2048
            val width = info.size.width
            val height = info.size.height
            val largerSide = maxOf(width, height)
            if (largerSide > maxDimension) {
                val scale = largerSide.toFloat() / maxDimension
                decoder.setTargetSize(
                    (width / scale).roundToInt(),
                    (height / scale).roundToInt()
                )
            }
            // The crop is drawn on a software canvas, which takes no hardware bitmaps.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (error: Exception) {
        Timber.e(error, "Failed to decode bitmap from $uri")
        null
    }
}
