package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

/** Narrowest dialog (280 dp) without its padding, so that a centered icon has the dialog's middle. */
private val MinContentWidth = 232.dp
private val SectionSpacing = 16.dp

/**
 * Material's [AlertDialog], except that icon, title and text scroll as one above the fixed buttons.
 * Material never scrolls them, so a phone in landscape or a large font cuts them off.
 *
 * [text] is measured without a height limit: it must not scroll vertically itself unless it has a
 * maximum height.
 */
@Composable
fun AppAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: @Composable (() -> Unit)? = null,
    icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null,
    text: @Composable (() -> Unit)? = null,
    shape: Shape = AlertDialogDefaults.shape,
    containerColor: Color = AlertDialogDefaults.containerColor,
    properties: DialogProperties = DialogProperties(),
) {
    val iconColor = AlertDialogDefaults.iconContentColor
    val titleColor = AlertDialogDefaults.titleContentColor
    AlertDialog(
        onDismissRequest = onDismissRequest,
        confirmButton = confirmButton,
        modifier = modifier,
        dismissButton = dismissButton,
        text = {
            Column(
                modifier = Modifier
                    .widthIn(min = MinContentWidth)
                    .verticalScroll(rememberScrollState())
            ) {
                if (icon != null) {
                    Box(Modifier.padding(bottom = SectionSpacing).align(Alignment.CenterHorizontally)) {
                        CompositionLocalProvider(LocalContentColor provides iconColor, content = icon)
                    }
                }
                if (title != null) {
                    Box(
                        Modifier
                            .padding(bottom = if (text != null) SectionSpacing else 0.dp)
                            .align(if (icon == null) Alignment.Start else Alignment.CenterHorizontally)
                    ) {
                        CompositionLocalProvider(LocalContentColor provides titleColor) {
                            ProvideTextStyle(MaterialTheme.typography.headlineSmall, title)
                        }
                    }
                }
                text?.invoke()
            }
        },
        shape = shape,
        containerColor = containerColor,
        properties = properties,
    )
}
