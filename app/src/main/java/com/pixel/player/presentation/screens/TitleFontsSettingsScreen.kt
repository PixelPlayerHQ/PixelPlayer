package com.pixel.player.presentation.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.pixel.player.R
import com.pixel.player.data.preferences.TitleFont
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.WholeWordAutoSize
import com.pixel.player.presentation.components.pressMorphClip
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.viewmodel.TitleFontViewModel
import com.pixel.player.ui.theme.LocalTitleFont
import com.pixel.player.ui.theme.LocalUseSystemFont
import com.pixel.player.ui.theme.LocalVariedAlbumTitles
import com.pixel.player.ui.theme.SegmentedGroupCorner
import com.pixel.player.ui.theme.SegmentedRowCorner
import com.pixel.player.ui.theme.SegmentedRowGap

private val PreviewShape = RoundedCornerShape(28.dp)
private val PreviewTitleAutoSize = WholeWordAutoSize(maxFontSizeSp = 64f, minFontSizeSp = 16f, stepSp = 2f)

private val FirstRowShape = RoundedCornerShape(topStart = SegmentedGroupCorner, topEnd = SegmentedGroupCorner)
private val LastRowShape = RoundedCornerShape(bottomStart = SegmentedGroupCorner, bottomEnd = SegmentedGroupCorner)

@get:StringRes
private val TitleFont.labelRes: Int
    get() = when (this) {
        TitleFont.DEFAULT -> R.string.title_fonts_default
        TitleFont.ROUNDED -> R.string.title_fonts_rounded
        TitleFont.WIDE -> R.string.title_fonts_wide
        TitleFont.CONDENSED -> R.string.title_fonts_condensed
        TitleFont.SLANTED -> R.string.title_fonts_slanted
        TitleFont.LIGHT -> R.string.title_fonts_light
        TitleFont.GEOMETRIC -> R.string.title_fonts_geometric
        TitleFont.SERIF -> R.string.title_fonts_serif
    }

/** Settings row that opens [TitleFontsSettingsScreen] and names the chosen font. */
@Composable
fun TitleFontSelectorItem(onOpenScreen: () -> Unit, modifier: Modifier = Modifier) {
    SettingsItem(
        title = stringResource(R.string.title_fonts_title),
        subtitle = stringResource(LocalTitleFont.current.labelRes),
        leadingIcon = { Icon(Icons.Rounded.Title, null, tint = MaterialTheme.colorScheme.secondary) },
        trailingIcon = {
            Icon(
                Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                stringResource(R.string.cd_open),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        modifier = modifier,
        onClick = onOpenScreen
    )
}

/** Every title font, shown in itself, below the Home title as it looks now. */
@Composable
fun TitleFontsSettingsScreen(onBackClick: () -> Unit) {
    val viewModel: TitleFontViewModel = hiltViewModel()
    val selectedFont = LocalTitleFont.current
    val usesSystemFont = LocalUseSystemFont.current
    val lazyListState = rememberLazyListState()

    CollapsibleTopBarScreen(
        title = stringResource(R.string.title_fonts_title),
        onBackClick = onBackClick,
        lazyListState = lazyListState
    ) { topBar ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .fillMaxSize()
                .selectableGroup(),
            contentPadding = screenContentPadding(
                topBar = topBar,
                top = 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = MiniPlayerHeight +
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(SegmentedRowGap)
        ) {
            item(key = "preview", contentType = "preview") {
                Column(modifier = Modifier.padding(bottom = 14.dp)) {
                    HomeTitlePreview()
                    Text(
                        text = stringResource(R.string.title_fonts_description),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp, top = 16.dp, end = 12.dp)
                    )
                    if (usesSystemFont) {
                        Text(
                            text = stringResource(
                                R.string.title_fonts_system_font_note,
                                stringResource(R.string.setcat_system_font_title)
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 12.dp)
                        )
                    }
                }
            }
            itemsIndexed(
                items = TitleFont.entries,
                key = { _, font -> font.storageKey },
                contentType = { _, _ -> "title_font" }
            ) { index, font ->
                TitleFontRow(
                    font = font,
                    isSelected = font == selectedFont,
                    onSelect = { viewModel.setTitleFont(font) },
                    modifier = when (index) {
                        0 -> Modifier.clip(FirstRowShape)
                        TitleFont.entries.lastIndex -> Modifier.clip(LastRowShape)
                        else -> Modifier
                    }
                )
            }
            item(key = "varied_album_titles", contentType = "switch") {
                SwitchSettingItem(
                    title = stringResource(R.string.title_fonts_varied_albums_title),
                    subtitle = stringResource(R.string.title_fonts_varied_albums_subtitle),
                    checked = LocalVariedAlbumTitles.current,
                    onCheckedChange = viewModel::setVariedAlbumTitles,
                    enabled = selectedFont == TitleFont.DEFAULT,
                    leadingIcon = {
                        Icon(Icons.Rounded.Title, null, tint = MaterialTheme.colorScheme.secondary)
                    },
                    modifier = Modifier
                        .padding(top = 14.dp)
                        .clip(RoundedCornerShape(SegmentedGroupCorner))
                )
            }
        }
    }
}

@Composable
private fun HomeTitlePreview() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, PreviewShape)
            .height(184.dp)
            .padding(horizontal = 24.dp, vertical = 20.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        BasicText(
            text = stringResource(R.string.home_your_mix_title),
            style = rememberYourMixTitleStyle().copy(color = MaterialTheme.colorScheme.onSurface),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            autoSize = PreviewTitleAutoSize
        )
    }
}

@Composable
private fun TitleFontRow(
    font: TitleFont,
    isSelected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val contentColor = if (isSelected) colors.onPrimaryContainer else colors.onSurface
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        color = if (isSelected) colors.primaryContainer else colors.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .pressMorphClip(
                interactionSource = interactionSource,
                restCorner = if (isSelected) SegmentedGroupCorner else SegmentedRowCorner
            )
            .selectable(
                selected = isSelected,
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                role = Role.RadioButton,
                onClick = onSelect
            )
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 72.dp)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // The Home title's style in this row's font, whatever font the app uses now.
            CompositionLocalProvider(LocalTitleFont provides font, LocalUseSystemFont provides false) {
                val nameStyle = rememberYourMixTitleStyle().copy(fontSize = 22.sp, lineHeight = 28.sp)
                // Shows the font also where the name's alphabet comes from the system font.
                Text(
                    text = stringResource(R.string.title_fonts_sample),
                    style = nameStyle,
                    color = contentColor,
                    maxLines = 1,
                    modifier = Modifier
                        .widthIn(min = 56.dp)
                        .clearAndSetSemantics { }
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(SettingsTextSpacing)
                ) {
                    Text(text = stringResource(font.labelRes), style = nameStyle, color = contentColor)
                    if (font == TitleFont.DEFAULT) {
                        Text(
                            text = stringResource(R.string.title_fonts_default_description),
                            style = settingsSubtitleStyle(),
                            color = contentColor.copy(alpha = 0.75f)
                        )
                    }
                }
            }
            if (isSelected) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = contentColor)
            }
        }
    }
}
