package com.pixel.player.presentation.components

import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults.topAppBarColors
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.ui.theme.RoundedSans
import com.pixel.player.ui.theme.PixelPlayerStatusBarStyle
import androidx.compose.ui.res.stringResource

@Composable
fun GenreGradientTopBar(
    title: String,
    startColor: Color,
    endColor: Color,
    contentColor: Color,
    scrollBehavior: TopAppBarScrollBehavior,
    onNavigationIconClick: () -> Unit,
) {
    val gradientBrush = remember(startColor, endColor) {
        Brush.verticalGradient(colors = listOf(startColor, endColor))
    }

    PixelPlayerStatusBarStyle(color = startColor)

    LargeTopAppBar(
        scrollBehavior = scrollBehavior,
        title = {
            Text(
                modifier = Modifier.padding(start = 6.dp),
                text = title,
                color = contentColor,
                fontFamily = RoundedSans
            )
        },
        expandedHeight = 160.dp,
        modifier = Modifier.background(brush = gradientBrush),
        navigationIcon = {
            IconButton(
                modifier = Modifier.padding(start = 10.dp),
                onClick = onNavigationIconClick,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = contentColor
                )
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.auth_cd_back),
                    tint = startColor
                )
            }
        },
        colors = topAppBarColors(
            containerColor = Color.Transparent,
            scrolledContainerColor = Color.Transparent,
            titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            navigationIconContentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    )
}


/** Width of everything in [HomeGradientTopBar] but the app's name: buttons, icons and padding. */
private val HomeTopBarWidthWithoutName = 286.dp

@Composable
fun HomeGradientTopBar(
    onNavigationIconClick: () -> Unit,
    onMoreOptionsClick: () -> Unit,
    onBetaClick: () -> Unit,
    onStreamingClick: () -> Unit,
    onMenuClick: () -> Unit,
    isScrolled: Boolean = false,
    // The What's New dialog grows out of the changelog button and fades it while open.
    onChangelogPositioned: (LayoutCoordinates) -> Unit = {},
    changelogProgress: () -> Float = { 0f },
) {
    val scrolledColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val buttonShapes = IconButtonDefaults.shapes()

    PixelPlayerStatusBarStyle(color = scrolledColor)

    val scrolledAlpha = animateFloatAsState(
        targetValue = if (isScrolled) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "topbar_alpha_transition"
    )

    TopAppBar(
        modifier = Modifier.drawBehind { drawRect(scrolledColor, alpha = scrolledAlpha.value) },
        title = { },
        navigationIcon = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.padding(start = 12.dp)
            ) {
                // Opens the app sidebar (shortcuts such as Listening Stats and Equalizer).
                FilledIconButton(
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    onClick = onMenuClick,
                    shapes = buttonShapes
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Menu,
                        contentDescription = stringResource(R.string.sidebar_open)
                    )
                }
                FilledTonalButton(
                    shapes = ButtonDefaults.shapes(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    onClick = onBetaClick
                ) {
                    val appName = stringResource(R.string.app_name)
                    val nameStyle = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    val textMeasurer = rememberTextMeasurer(cacheSize = 1)
                    val nameWidth = with(LocalDensity.current) {
                        remember(textMeasurer, appName, nameStyle) {
                            textMeasurer.measure(appName, nameStyle, maxLines = 1)
                        }.size.width.toDp()
                    }
                    // A narrow window has no room for the name beside the other buttons.
                    val showName =
                        LocalWindowInfo.current.containerDpSize.width >= HomeTopBarWidthWithoutName + nameWidth
                    Icon(
                        painter = painterResource(R.drawable.pixelplayer_base_monochrome),
                        contentDescription = if (showName) null else appName,
                        modifier = Modifier.size(20.dp)
                    )
                    if (showName) {
                        Text(
                            text = appName,
                            style = nameStyle,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }
        },
        actions = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(end = 14.dp)
            ) {
                FilledIconButton(
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    onClick = onStreamingClick,
                    shapes = buttonShapes
                ) {
                    Icon(
                          imageVector = Icons.Rounded.Cloud,
                          contentDescription = stringResource(R.string.presentation_batch_g_streaming_title)
                    )
                }
                FilledIconButton(
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    onClick = onMoreOptionsClick,
                    shapes = buttonShapes,
                    modifier = Modifier
                        .onGloballyPositioned(onChangelogPositioned)
                        .graphicsLayer { alpha = (1f - changelogProgress() / 0.3f).coerceIn(0f, 1f) }
                ) {
                    Icon(
                        painter = painterResource(R.drawable.round_newspaper_24),
                        contentDescription = stringResource(R.string.presentation_batch_g_topbar_cd_changelog)
                    )
                }
                FilledIconButton(
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    onClick = onNavigationIconClick,
                    shapes = buttonShapes
                ) {
                    Icon(
                        painter = painterResource(R.drawable.rounded_settings_24),
                        contentDescription = stringResource(R.string.settings_top_bar_title)
                    )
                }
            }
        },
        colors = topAppBarColors(
            containerColor = Color.Transparent
        )
    )
}
