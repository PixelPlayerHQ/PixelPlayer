package com.lostf1sh.pixelplayeross.presentation.navidrome.favorites

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeFavoriteSyncChoice
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.res.pluralStringResource
import com.lostf1sh.pixelplayeross.data.navidrome.FavoriteLinkRemoval
import com.lostf1sh.pixelplayeross.data.navidrome.FavoriteLinkRemovalSide
import com.lostf1sh.pixelplayeross.data.navidrome.FavoriteLinkUnavailableReason
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeFavoriteLinkPreview
import com.lostf1sh.pixelplayeross.data.navidrome.firstLinkRemoval
import com.lostf1sh.pixelplayeross.data.navidrome.firstLinkUnavailableReason
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/**
 * Asks once per Subsonic server how liked songs and server stars are combined, for new servers
 * and for accounts signed in before favourite sync existed. Nothing syncs until it is answered.
 */
@Composable
fun NavidromeFavoriteLinkPromptHost(
    viewModel: NavidromeFavoriteLinkViewModel = hiltViewModel()
) {
    val shouldPrompt by viewModel.shouldPrompt.collectAsStateWithLifecycle()
    if (!shouldPrompt) return
    NavidromeFavoriteLinkDialog(
        viewModel = viewModel,
        declineLabel = stringResource(R.string.navidrome_favorites_link_decline),
        onDecline = { viewModel.choose(NavidromeFavoriteSyncChoice.OFF) },
        onDismiss = viewModel::postpone,
        onChosen = {}
    )
}

/**
 * The first-link question with a live count of what each option changes.
 *
 * @param onDecline The secondary button: turn sync off (prompt) or keep it off (settings).
 * @param onDismiss Back press or tap outside; not an answer.
 */
@Composable
fun NavidromeFavoriteLinkDialog(
    viewModel: NavidromeFavoriteLinkViewModel,
    declineLabel: String,
    onDecline: () -> Unit,
    onDismiss: () -> Unit,
    onChosen: () -> Unit
) {
    val preview by viewModel.preview.collectAsStateWithLifecycle()
    val targetAccountId by viewModel.targetAccountId.collectAsStateWithLifecycle()
    val serverName by viewModel.serverName.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel, targetAccountId) {
        if (targetAccountId != null) viewModel.loadPreview()
    }
    key(targetAccountId) {
        FavoriteLinkDialogContent(
            accountKey = targetAccountId,
            serverName = serverName,
            preview = preview,
            declineLabel = declineLabel,
            onConfirm = { choice ->
                viewModel.choose(choice)
                onChosen()
            },
            onDecline = onDecline,
            onDismiss = onDismiss
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FavoriteLinkDialogContent(
    accountKey: String?,
    serverName: String?,
    preview: FavoriteLinkPreviewUi,
    declineLabel: String,
    onConfirm: (NavidromeFavoriteSyncChoice) -> Unit,
    onDecline: () -> Unit,
    onDismiss: () -> Unit
) {
    // Merge is always the starting point, also after signing in to the same server again: it never removes anything.
    var selected by rememberSaveable(accountKey) { mutableStateOf(NavidromeFavoriteSyncChoice.MERGE) }
    var confirming by rememberSaveable(accountKey) { mutableStateOf<NavidromeFavoriteSyncChoice?>(null) }
    val cardShape = AbsoluteSmoothCornerShape(30.dp, 60)
    val optionShape = AbsoluteSmoothCornerShape(18.dp, 60)
    val counted = (preview as? FavoriteLinkPreviewUi.Ready)?.preview
    // An option that stops being available (counts reloading) falls back to Merge.
    val effectiveSelected = selected.takeIf { firstLinkUnavailableReason(it, counted) == null }
        ?: NavidromeFavoriteSyncChoice.MERGE
    val pendingRemoval = confirming?.let { choice -> counted?.let { firstLinkRemoval(choice, it) } }

    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            shape = cardShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 8.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val choice = confirming
                if (choice != null && pendingRemoval != null) {
                    RemovalConfirmation(
                        removal = pendingRemoval,
                        onBack = { confirming = null },
                        onConfirm = { onConfirm(choice) }
                    )
                } else {
                    DialogHeader(
                        title = stringResource(R.string.navidrome_favorites_link_title),
                        warning = false
                    )

                    Text(
                        text = serverName?.let { stringResource(R.string.navidrome_favorites_link_body, it) }
                            ?: stringResource(R.string.navidrome_favorites_link_body_generic),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Column(
                        modifier = Modifier.selectableGroup(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FavoriteLinkOption(
                            title = stringResource(R.string.navidrome_favorites_mode_merge_title),
                            body = stringResource(R.string.navidrome_favorites_mode_merge_body),
                            counts = counted?.let {
                                stringResource(R.string.navidrome_favorites_counts_merge, it.serverOnly, it.appOnly)
                            },
                            unavailableReason = null,
                            selected = effectiveSelected == NavidromeFavoriteSyncChoice.MERGE,
                            shape = optionShape,
                            onSelect = { selected = NavidromeFavoriteSyncChoice.MERGE }
                        )
                        FavoriteLinkOption(
                            title = stringResource(R.string.navidrome_favorites_mode_server_title),
                            body = stringResource(R.string.navidrome_favorites_mode_server_body),
                            counts = counted?.let {
                                stringResource(R.string.navidrome_favorites_counts_server, it.serverOnly, it.appOnly)
                            },
                            unavailableReason = unavailableText(NavidromeFavoriteSyncChoice.SERVER, counted),
                            selected = effectiveSelected == NavidromeFavoriteSyncChoice.SERVER,
                            shape = optionShape,
                            onSelect = { selected = NavidromeFavoriteSyncChoice.SERVER }
                        )
                        FavoriteLinkOption(
                            title = stringResource(R.string.navidrome_favorites_mode_app_title),
                            body = stringResource(R.string.navidrome_favorites_mode_app_body),
                            counts = counted?.let {
                                stringResource(R.string.navidrome_favorites_counts_app, it.appOnly, it.serverOnly)
                            },
                            unavailableReason = unavailableText(NavidromeFavoriteSyncChoice.APP, counted),
                            selected = effectiveSelected == NavidromeFavoriteSyncChoice.APP,
                            shape = optionShape,
                            onSelect = { selected = NavidromeFavoriteSyncChoice.APP }
                        )
                    }

                    val status = when (preview) {
                        FavoriteLinkPreviewUi.Loading -> stringResource(R.string.navidrome_favorites_counts_loading)
                        FavoriteLinkPreviewUi.LibraryPending ->
                            stringResource(R.string.navidrome_favorites_counts_library_pending)
                        FavoriteLinkPreviewUi.Failed -> stringResource(R.string.navidrome_favorites_counts_failed)
                        is FavoriteLinkPreviewUi.Ready -> null
                    }
                    status?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = stringResource(R.string.navidrome_favorites_link_footer),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = onDecline) { Text(declineLabel) }
                        Button(
                            onClick = {
                                val removal = counted?.let { firstLinkRemoval(effectiveSelected, it) }
                                if (removal != null) confirming = effectiveSelected else onConfirm(effectiveSelected)
                            }
                        ) {
                            Text(stringResource(R.string.navidrome_favorites_link_confirm))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun unavailableText(
    choice: NavidromeFavoriteSyncChoice,
    counted: NavidromeFavoriteLinkPreview?
): String? = when (firstLinkUnavailableReason(choice, counted)) {
    FavoriteLinkUnavailableReason.NO_APP_LIKES -> stringResource(R.string.navidrome_favorites_unavailable_no_app_likes)
    FavoriteLinkUnavailableReason.COUNTS_UNKNOWN ->
        stringResource(R.string.navidrome_favorites_unavailable_counts_unknown)
    null -> null
}

@Composable
private fun DialogHeader(title: String, warning: Boolean) {
    val container = if (warning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
    val content = if (warning) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(shape = CircleShape, color = container) {
            Icon(
                imageVector = if (warning) Icons.Rounded.Warning else Icons.Rounded.Favorite,
                contentDescription = null,
                tint = content,
                modifier = Modifier
                    .padding(10.dp)
                    .size(24.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            fontFamily = RoundedSans,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f)
        )
    }
}

/** Second step for an option that removes likes or stars: states exactly how many and where. */
@Composable
private fun RemovalConfirmation(
    removal: FavoriteLinkRemoval,
    onBack: () -> Unit,
    onConfirm: () -> Unit
) {
    val count = removal.count
    val (title, body) = when (removal.side) {
        FavoriteLinkRemovalSide.APP ->
            pluralStringResource(R.plurals.navidrome_favorites_confirm_title_app, count, count) to
                pluralStringResource(R.plurals.navidrome_favorites_confirm_body_app, count, count)
        FavoriteLinkRemovalSide.SERVER ->
            pluralStringResource(R.plurals.navidrome_favorites_confirm_title_server, count, count) to
                pluralStringResource(R.plurals.navidrome_favorites_confirm_body_server, count, count)
    }
    DialogHeader(title = title, warning = true)
    Text(
        text = body,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextButton(onClick = onBack) { Text(stringResource(R.string.navidrome_favorites_confirm_back)) }
        Button(
            onClick = onConfirm,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError
            )
        ) {
            Text(stringResource(R.string.navidrome_favorites_confirm_remove, count))
        }
    }
}

@Composable
private fun FavoriteLinkOption(
    title: String,
    body: String,
    counts: String?,
    unavailableReason: String?,
    selected: Boolean,
    shape: AbsoluteSmoothCornerShape,
    onSelect: () -> Unit
) {
    val enabled = unavailableReason == null
    val disabledAlpha = 0.38f
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        shape = shape,
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            // The row carries the click and the radio semantics.
            RadioButton(selected = selected, onClick = null, enabled = enabled)
            Spacer(modifier = Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else disabledAlpha)
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else disabledAlpha)
                )
                when {
                    unavailableReason != null -> Text(
                        text = unavailableReason,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    counts != null -> Text(
                        text = counts,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

/**
 * Dashboard switch for favourite sync of account [accountId]. Turning it on asks the first-link
 * question again, since turning it off dropped the sync state.
 */
@Composable
fun NavidromeFavoritesSyncSetting(
    accountId: String?,
    enabled: Boolean,
    viewModel: NavidromeFavoriteLinkViewModel = hiltViewModel()
) {
    LaunchedEffect(viewModel, accountId) { viewModel.bindAccount(accountId) }
    val syncState by viewModel.syncState.collectAsStateWithLifecycle()
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val checked = syncState.isEnabled

    if (showDialog) {
        NavidromeFavoriteLinkDialog(
            viewModel = viewModel,
            declineLabel = stringResource(R.string.navidrome_favorites_link_cancel),
            onDecline = { showDialog = false },
            onDismiss = { showDialog = false },
            onChosen = { showDialog = false }
        )
    }

    val onCheckedChange: (Boolean) -> Unit = { on ->
        if (on) showDialog = true else viewModel.choose(NavidromeFavoriteSyncChoice.OFF)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            ),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Favorite,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.navidrome_favorites_setting_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = RoundedSans,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = stringResource(R.string.navidrome_favorites_setting_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = RoundedSans,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // The row carries the toggle and its semantics.
            Switch(checked = checked, onCheckedChange = null, enabled = enabled)
        }
    }
}
