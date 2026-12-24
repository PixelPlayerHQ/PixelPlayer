package com.pixel.player.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.R
import com.pixel.player.data.preferences.DEFAULT_NAV_BAR_CORNER_RADIUS
import com.pixel.player.data.preferences.MAX_NAV_BAR_CORNER_RADIUS
import com.pixel.player.data.preferences.MIN_NAV_BAR_CORNER_RADIUS
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape
import com.pixel.player.data.preferences.NavBarStyle
import com.pixel.player.presentation.components.ExpressiveBackButton
import com.pixel.player.presentation.components.resolveNavBarSurfaceHeight
import com.pixel.player.presentation.components.rememberSyncedSliderState
import com.pixel.player.presentation.components.sliderSemantics
import androidx.compose.ui.res.stringResource

/**
 * Full-screen corner radius picker for the setup flow. Settings use [NavBarStyleSettingsScreen],
 * which adjusts the radius together with the style and compact mode.
 */
@Composable
fun NavBarCornerRadiusContent(
    initialRadius: Float,
    onRadiusChange: (Int) -> Unit,
    onDone: () -> Unit,
    onBack: () -> Unit,
    isFullWidth: Boolean,
    isCompactMode: Boolean = false
) {
    fun Float.safeRadius(): Float =
        coerceIn(MIN_NAV_BAR_CORNER_RADIUS.toFloat(), MAX_NAV_BAR_CORNER_RADIUS.toFloat())

    var sliderValue by remember { mutableFloatStateOf(initialRadius.safeRadius()) }
    val hasBeenAdjusted = sliderValue != DEFAULT_NAV_BAR_CORNER_RADIUS.toFloat()

    val haptic = LocalHapticFeedback.current

    LaunchedEffect(initialRadius) {
        sliderValue = initialRadius.safeRadius()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { },
                navigationIcon = {
                    ExpressiveBackButton(
                        onClick = onBack,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                },
                actions = {
                    Button(
                        onClick = {
                            onRadiusChange(sliderValue.toInt().coerceIn(MIN_NAV_BAR_CORNER_RADIUS, MAX_NAV_BAR_CORNER_RADIUS))
                            onDone()
                        },
                        shapes = ButtonDefaults.shapes(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier.padding(end = 16.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(stringResource(R.string.action_done))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(top = paddingValues.calculateTopPadding())
                .padding(bottom = if (isFullWidth) 0.dp else paddingValues.calculateBottomPadding())
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(24.dp))
                
                Text(
                    text = stringResource(R.string.presentation_batch_b_navbar_adjust_title),
                    style = MaterialTheme.typography.displaySmall.copy(
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                
                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = stringResource(R.string.presentation_batch_b_navbar_adjust_subtitle),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 32.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.presentation_batch_b_corner_radius_label),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )

                            if (hasBeenAdjusted) {
                                FilledTonalButton(
                                    onClick = {
                                        sliderValue = DEFAULT_NAV_BAR_CORNER_RADIUS.toFloat()
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    shapes = ButtonDefaults.shapes(),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier.heightIn(min = 32.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.Refresh,
                                        contentDescription = stringResource(R.string.cd_reset),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text(stringResource(R.string.action_reset), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RoundedCorner,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Box(modifier = Modifier.weight(1f)) {
                                Slider(
                                    state = rememberSyncedSliderState(
                                        value = sliderValue,
                                        valueRange = MIN_NAV_BAR_CORNER_RADIUS.toFloat()..MAX_NAV_BAR_CORNER_RADIUS.toFloat()
                                    ),
                                    onValueChange = {
                                        if (sliderValue != it) {
                                            if (it.toInt() != sliderValue.toInt()) {
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                            sliderValue = it.safeRadius()
                                        }
                                    },
                                    colors = SliderDefaults.colors(
                                        thumbColor = MaterialTheme.colorScheme.primary,
                                        activeTrackColor = MaterialTheme.colorScheme.primary,
                                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .sliderSemantics(
                                            name = stringResource(R.string.presentation_batch_b_corner_radius_label),
                                            value = stringResource(R.string.presentation_batch_b_corner_dp_format, sliderValue.toInt())
                                        ),
                                    track = { sliderState ->
                                        SliderDefaults.Track(
                                            sliderState = sliderState,
                                            trackCornerSize = 14.dp,
                                            modifier = Modifier.height(36.dp)
                                        )
                                    }
                                )
                            }
                            
                            Text(
                                modifier = Modifier.widthIn(min = 46.dp),
                                maxLines = 1,
                                text = stringResource(
                                    R.string.presentation_batch_b_corner_dp_format,
                                    sliderValue.toInt()
                                ),
                                textAlign = TextAlign.Center,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                val bottomPadding = paddingValues.calculateBottomPadding()
                val previewHeight = resolveNavBarSurfaceHeight(
                    navBarStyle = if (isFullWidth) NavBarStyle.FULL_WIDTH else NavBarStyle.DEFAULT,
                    systemNavBarInset = bottomPadding,
                    compactMode = isCompactMode
                )
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(previewHeight)
                        .padding(horizontal = if (isFullWidth) 0.dp else bottomPadding),
                    color = MaterialTheme.colorScheme.onBackground,
                    shape = if (isFullWidth) {
                        AbsoluteSmoothCornerShape(
                            cornerRadiusTL = sliderValue.dp,
                            smoothnessAsPercentTL = 60,
                            cornerRadiusTR = sliderValue.dp,
                            smoothnessAsPercentTR = 60,
                            cornerRadiusBL = 0.dp,
                            smoothnessAsPercentBL = 60,
                            cornerRadiusBR = 0.dp,
                            smoothnessAsPercentBR = 60
                        )
                    } else {
                        AbsoluteSmoothCornerShape(
                            cornerRadiusTL = 10.dp,
                            smoothnessAsPercentBL = 60,
                            cornerRadiusTR = 10.dp,
                            smoothnessAsPercentBR = 60,
                            cornerRadiusBR = sliderValue.dp,
                            smoothnessAsPercentTL = 60,
                            cornerRadiusBL = sliderValue.dp,
                            smoothnessAsPercentTR = 60
                        )
                    }
                ) {

                }
            }
        }
    }
}
