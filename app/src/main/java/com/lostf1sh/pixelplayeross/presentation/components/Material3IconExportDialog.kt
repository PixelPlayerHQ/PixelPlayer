package com.lostf1sh.pixelplayeross.presentation.components

import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.utils.DEFAULT_ICON_EXPORT_SIZE_PX
import com.lostf1sh.pixelplayeross.utils.DEFAULT_ICON_INSET_FRACTION
import com.lostf1sh.pixelplayeross.utils.ICON_EXPORT_GALLERY_SUBFOLDER
import com.lostf1sh.pixelplayeross.utils.IconExportPalette
import com.lostf1sh.pixelplayeross.utils.IconExportShape
import com.lostf1sh.pixelplayeross.utils.IconExportSpec
import com.lostf1sh.pixelplayeross.utils.buildIconExportFileName
import com.lostf1sh.pixelplayeross.utils.cornerFraction
import com.lostf1sh.pixelplayeross.utils.resolveIconColors
import com.lostf1sh.pixelplayeross.utils.saveMaterial3IconToGallery
import com.lostf1sh.pixelplayeross.utils.shareMaterial3Icon
import kotlinx.coroutines.launch
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/**
 * Previews the app icon in the current theme's colors and exports it as a PNG: to the gallery,
 * shared, or through [onSaveAsRequest], whose document picker the caller hosts so a save survives
 * activity recreation. [isExternalExporting] reports that save back while it runs.
 */
@Composable
fun Material3IconExportDialog(
    onSaveAsRequest: (spec: IconExportSpec, suggestedFileName: String) -> Unit,
    onDismiss: () -> Unit,
    isExternalExporting: Boolean = false,
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val coroutineScope = rememberCoroutineScope()

    var selectedShape by rememberSaveable { mutableStateOf(IconExportShape.SQUARE) }
    var selectedPalette by rememberSaveable { mutableStateOf(IconExportPalette.PRIMARY_CONTAINER) }
    var isExporting by remember { mutableStateOf(false) }
    val isBusy = isExporting || isExternalExporting

    val resolvedColors = remember(colorScheme, selectedPalette) {
        resolveIconColors(colorScheme, selectedPalette)
    }

    val currentSpec = IconExportSpec(
        sizePx = DEFAULT_ICON_EXPORT_SIZE_PX,
        shape = selectedShape,
        backgroundArgb = resolvedColors.background.toArgb(),
        foregroundArgb = resolvedColors.foreground.toArgb(),
        insetFraction = DEFAULT_ICON_INSET_FRACTION,
    )

    val exportedGalleryMessage = stringResource(
        R.string.toast_about_icon_exported_gallery,
        ICON_EXPORT_GALLERY_SUBFOLDER,
    )
    val exportFailedMessage = stringResource(R.string.toast_about_icon_export_failed)
    val shareChooserTitle = stringResource(R.string.about_icon_export_share_chooser)

    Dialog(
        onDismissRequest = {
            if (!isBusy) onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .padding(20.dp)
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            shape = AbsoluteSmoothCornerShape(30.dp, 60),
            color = colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.about_icon_export_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.about_icon_export_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    IconButton(
                        onClick = onDismiss,
                        enabled = !isBusy,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.licenses_cd_close),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                IconPreviewStage(
                    shape = selectedShape,
                    palette = selectedPalette,
                    modifier = Modifier.size(220.dp),
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = stringResource(
                        R.string.about_icon_export_resolution_format,
                        DEFAULT_ICON_EXPORT_SIZE_PX,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(16.dp))

                PaletteSwatchRow(
                    selectedPalette = selectedPalette,
                    enabled = !isBusy,
                    onSelectPalette = { selectedPalette = it },
                )

                Spacer(modifier = Modifier.height(14.dp))

                ShapeSelectorRow(
                    selectedShape = selectedShape,
                    enabled = !isBusy,
                    onSelectShape = { selectedShape = it },
                )

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            if (isBusy) return@Button
                            val spec = currentSpec
                            val fileName = buildIconExportFileName(selectedShape, selectedPalette)
                            coroutineScope.launch {
                                isExporting = true
                                val result = saveMaterial3IconToGallery(context, spec, fileName)
                                isExporting = false
                                val toastText = if (result.isSuccess) {
                                    exportedGalleryMessage
                                } else {
                                    exportFailedMessage
                                }
                                Toast.makeText(context, toastText, Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = colorScheme.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.about_icon_export_action),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    FilledTonalIconButton(
                        onClick = {
                            if (isBusy) return@FilledTonalIconButton
                            onSaveAsRequest(
                                currentSpec,
                                buildIconExportFileName(selectedShape, selectedPalette),
                            )
                        },
                        enabled = !isBusy,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SaveAs,
                            contentDescription = stringResource(R.string.cd_about_icon_export_save_as),
                        )
                    }

                    FilledTonalIconButton(
                        onClick = {
                            if (isBusy) return@FilledTonalIconButton
                            val spec = currentSpec
                            coroutineScope.launch {
                                isExporting = true
                                val result = shareMaterial3Icon(context, spec, shareChooserTitle)
                                isExporting = false
                                if (result.isFailure) {
                                    Toast.makeText(context, exportFailedMessage, Toast.LENGTH_SHORT)
                                        .show()
                                }
                            }
                        },
                        enabled = !isBusy,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = stringResource(R.string.cd_about_icon_export_share),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun IconPreviewStage(
    shape: IconExportShape,
    palette: IconExportPalette,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val colors = remember(colorScheme, palette) {
        resolveIconColors(colorScheme, palette)
    }
    val animatedBackground by animateColorAsState(
        targetValue = colors.background,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "IconExportBackgroundColor",
    )
    val animatedForeground by animateColorAsState(
        targetValue = colors.foreground,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "IconExportForegroundColor",
    )

    // Corners as a fraction of the side, like the exported PNG, whatever size the preview gets.
    val animatedCornerFraction by animateFloatAsState(
        targetValue = cornerFraction(shape),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "IconExportCornerFraction",
    )

    val glyphFraction = 1f - (DEFAULT_ICON_INSET_FRACTION * 2f)

    Surface(
        modifier = modifier,
        shape = AbsoluteSmoothCornerShape(24.dp, 60),
        color = colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .aspectRatio(1f)
                    .clip(FractionalCornerShape(animatedCornerFraction))
                    .background(animatedBackground),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.pixelplayer_base_monochrome),
                    contentDescription = stringResource(R.string.cd_about_icon_export_preview),
                    tint = animatedForeground,
                    modifier = Modifier.fillMaxSize(glyphFraction),
                )
            }
        }
    }
}

@Composable
private fun PaletteSwatchRow(
    selectedPalette: IconExportPalette,
    enabled: Boolean,
    onSelectPalette: (IconExportPalette) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme

    Row(
        modifier = Modifier.selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconExportPalette.entries.forEach { palette ->
            val colors = remember(colorScheme, palette) {
                resolveIconColors(colorScheme, palette)
            }
            val isSelected = palette == selectedPalette
            val label = stringResource(paletteLabelRes(palette))

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .border(
                        width = if (isSelected) 2.5.dp else 1.dp,
                        color = if (isSelected) {
                            colorScheme.primary
                        } else {
                            colorScheme.outlineVariant
                        },
                        shape = CircleShape,
                    )
                    .padding(3.dp)
                    .clip(CircleShape)
                    .background(colors.background)
                    .semantics { contentDescription = label }
                    .selectable(
                        selected = isSelected,
                        enabled = enabled,
                        role = Role.RadioButton,
                        onClick = { onSelectPalette(palette) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = colors.foreground,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(colors.foreground),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShapeSelectorRow(
    selectedShape: IconExportShape,
    enabled: Boolean,
    onSelectShape: (IconExportShape) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconExportShape.entries.forEach { shape ->
            val isSelected = shape == selectedShape
            FilterChip(
                selected = isSelected,
                onClick = { onSelectShape(shape) },
                enabled = enabled,
                label = {
                    Text(
                        text = stringResource(shapeLabelRes(shape)),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                shape = CircleShape,
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ),
            )
        }
    }
}

/** Corners rounded by [fraction] of the shorter side, matching the exported PNG at any size. */
private class FractionalCornerShape(private val fraction: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val radius = size.minDimension * fraction.coerceIn(0f, 0.5f)
        return Outline.Rounded(RoundRect(size.toRect(), CornerRadius(radius)))
    }
}

private fun shapeLabelRes(shape: IconExportShape): Int = when (shape) {
    IconExportShape.SQUARE -> R.string.about_icon_export_shape_square
    IconExportShape.ROUNDED -> R.string.about_icon_export_shape_rounded
    IconExportShape.CIRCLE -> R.string.about_icon_export_shape_circle
}

private fun paletteLabelRes(palette: IconExportPalette): Int = when (palette) {
    IconExportPalette.PRIMARY_CONTAINER -> R.string.about_icon_export_palette_primary_container
    IconExportPalette.PRIMARY -> R.string.about_icon_export_palette_primary
    IconExportPalette.SECONDARY_CONTAINER -> R.string.about_icon_export_palette_secondary
    IconExportPalette.TERTIARY_CONTAINER -> R.string.about_icon_export_palette_tertiary
    IconExportPalette.MONOCHROME_SURFACE -> R.string.about_icon_export_palette_surface
}
