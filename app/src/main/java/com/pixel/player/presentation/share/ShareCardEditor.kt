package com.pixel.player.presentation.share

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pixel.player.R
import com.pixel.player.presentation.components.ConnectedToggleButtonRow
import com.pixel.player.presentation.components.DialogSystemBarsStyle
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import timber.log.Timber

private val PreviewShape = RoundedCornerShape(20.dp)

/** Below this height the editor puts the card beside its controls instead of above them. */
private val SideBySideMaxHeight = 480.dp

/** Below this window width, half of it is too narrow for the three format buttons in one row. */
private val NarrowControlsMaxWidth = 600.dp

/**
 * Full-screen editor: live card preview, theme chips, layout options and a share toolbar. In a
 * short window the preview and the scrolling options sit side by side, under the share actions.
 */
@Composable
fun ShareCardEditorDialog(content: ShareCardContent, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        DialogSystemBarsStyle(background = MaterialTheme.colorScheme.surfaceContainerLowest)
        ShareCardEditor(content = content, onDismiss = onDismiss)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShareCardEditor(content: ShareCardContent, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val appIsDark = LocalPixelPlayerDarkTheme.current
    var options by remember(content) { mutableStateOf(ShareCardOptions.defaultFor(content, appIsDark)) }
    val artwork by produceState<ShareCardArtwork?>(null, content.subject) {
        value = loadShareCardArtwork(
            context = context,
            artworkUri = content.subject.artworkUri,
            fallbackKey = content.subject.title + content.subject.artist,
        )
    }
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    val chooserTitle = stringResource(R.string.share_card_chooser_title)
    val shareFailed = stringResource(R.string.share_card_share_failed)
    val saveFailed = stringResource(R.string.share_card_save_failed)
    val saved = stringResource(R.string.share_card_saved)

    fun export(failureMessage: String, action: suspend (Bitmap) -> Unit) {
        if (busy || artwork == null) return
        busy = true
        scope.launch {
            try {
                action(ShareCardExporter.capture(layer))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Share card export failed")
                Toast.makeText(context, failureMessage, Toast.LENGTH_SHORT).show()
            } finally {
                busy = false
            }
        }
    }

    val onShare = {
        export(shareFailed) { ShareCardExporter.share(context, it, content.fileStem, chooserTitle) }
    }
    val onSave = {
        export(saveFailed) {
            ShareCardExporter.saveToGallery(context, it, content.fileStem)
            Toast.makeText(context, saved, Toast.LENGTH_SHORT).show()
        }
    }

    val preview: @Composable (Modifier) -> Unit = { modifier ->
        ShareCardPreview(content = content, options = options, artwork = artwork, layer = layer, modifier = modifier)
    }
    val controls: @Composable (Boolean) -> Unit = { narrow ->
        ShareCardControls(content = content, options = options, narrow = narrow, onOptionsChange = { options = it })
    }
    val secondaryActions: @Composable () -> Unit = {
        IconButton(onClick = { options = options.withNextTheme() }) {
            Icon(Icons.Rounded.Palette, contentDescription = stringResource(R.string.share_card_cd_next_theme))
        }
        IconButton(onClick = { options = options.randomized(Random.Default) }) {
            Icon(Icons.Rounded.Casino, contentDescription = stringResource(R.string.share_card_cd_randomize))
        }
        IconButton(onClick = onSave, enabled = !busy && artwork != null) {
            Icon(Icons.Rounded.Download, contentDescription = stringResource(R.string.share_card_cd_save))
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLowest) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            // Stacked, the controls of a short window (split screen, a phone on its side) would
            // leave no room for the card.
            val sideBySide = maxHeight < SideBySideMaxHeight
            val narrowControls = sideBySide && maxWidth < NarrowControlsMaxWidth
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.share_card_cd_close))
                    }
                    Text(
                        text = stringResource(R.string.share_card_editor_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f).padding(start = 4.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (sideBySide) {
                        secondaryActions()
                        FilledIconButton(onClick = onShare) {
                            Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.share_card_cd_share))
                        }
                    }
                }

                if (sideBySide) {
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        preview(Modifier.weight(1f).fillMaxHeight().padding(start = 16.dp, top = 4.dp, bottom = 12.dp))
                        Box(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
                            controls(narrowControls)
                        }
                    }
                } else {
                    preview(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp, vertical = 12.dp))
                    controls(narrowControls)
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        HorizontalFloatingToolbar(
                            expanded = true,
                            colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
                            floatingActionButton = {
                                FloatingToolbarDefaults.VibrantFloatingActionButton(onClick = onShare) {
                                    Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.share_card_cd_share))
                                }
                            },
                        ) {
                            secondaryActions()
                        }
                    }
                }
            }
        }
    }
}

/** The card as it will be exported, scaled to fit; [layer] records it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShareCardPreview(
    content: ShareCardContent,
    options: ShareCardOptions,
    artwork: ShareCardArtwork?,
    layer: GraphicsLayer,
    modifier: Modifier = Modifier,
) {
    val previewDescription = stringResource(R.string.share_card_preview_description)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (artwork == null) {
            LoadingIndicator(Modifier.size(56.dp))
        } else {
            val colors = remember(artwork, options.tone, options.accentVariant) {
                shareCardColors(artwork.schemes, options.tone, options.accentVariant)
            }
            ShareCardFrame(
                aspect = options.aspect,
                layer = layer,
                modifier = Modifier
                    .shadow(12.dp, PreviewShape)
                    .clip(PreviewShape)
                    .semantics { contentDescription = previewDescription },
            ) {
                ShareCard(content = content, options = options, artwork = artwork.image, colors = colors)
            }
        }
    }
}

/** The card's options. When [narrow], the formats scroll sideways like the other options. */
@Composable
private fun ShareCardControls(
    content: ShareCardContent,
    options: ShareCardOptions,
    narrow: Boolean,
    onOptionsChange: (ShareCardOptions) -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
        ) {
            items(ShareCardTheme.entries, key = { it.name }, contentType = { "share_theme" }) { theme ->
                FilterChip(
                    selected = options.theme == theme,
                    onClick = { onOptionsChange(options.copy(theme = theme)) },
                    label = { Text(stringResource(theme.labelRes)) },
                )
            }
        }

        if (narrow) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                items(ShareCardAspect.entries, key = { it.name }, contentType = { "share_aspect" }) { aspect ->
                    FilterChip(
                        selected = options.aspect == aspect,
                        onClick = { onOptionsChange(options.copy(aspect = aspect)) },
                        label = { Text(stringResource(aspect.labelRes)) },
                    )
                }
            }
        } else {
            val aspectLabels = ShareCardAspect.entries.map { stringResource(it.labelRes) }
            val aspectLabelList = remember(aspectLabels) { aspectLabels.toImmutableList() }
            ConnectedToggleButtonRow(
                labels = aspectLabelList,
                selectedIndex = options.aspect.ordinal,
                onSelect = { onOptionsChange(options.copy(aspect = ShareCardAspect.entries[it])) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val dark = options.tone == ShareCardTone.DARK
            FilterChip(
                selected = dark,
                onClick = { onOptionsChange(options.copy(tone = if (dark) ShareCardTone.LIGHT else ShareCardTone.DARK)) },
                label = { Text(stringResource(if (dark) R.string.share_card_tone_dark else R.string.share_card_tone_light)) },
                leadingIcon = {
                    Icon(
                        if (dark) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
            )
            FilterChip(
                selected = options.showCover,
                onClick = { onOptionsChange(options.copy(showCover = !options.showCover)) },
                label = { Text(stringResource(R.string.share_card_option_cover)) },
            )
            if (content.hasOptionalTitle) {
                FilterChip(
                    selected = options.showTitleArtist,
                    onClick = { onOptionsChange(options.copy(showTitleArtist = !options.showTitleArtist)) },
                    label = { Text(stringResource(R.string.share_card_option_title_artist)) },
                )
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}
