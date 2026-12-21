package com.lostf1sh.pixelplayeross.presentation.navidrome.dashboard

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccountSummary
import com.lostf1sh.pixelplayeross.presentation.navidrome.auth.NavidromeLoginActivity
import com.lostf1sh.pixelplayeross.ui.theme.RoundedSans
import com.lostf1sh.pixelplayeross.utils.formatTimeAgo
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/**
 * The saved servers, one card each: name, server, sync status and an on/off switch, with rename
 * and remove in its menu. Tapping a card shows that server in the rest of the dashboard.
 */
@Composable
internal fun NavidromeAccountsSection(
    accounts: ImmutableList<NavidromeAccountSummary>,
    selectedAccountId: String?,
    syncStatuses: ImmutableMap<String, NavidromeAccountSyncStatus>,
    onSelect: (String) -> Unit,
    onSetEnabled: (String, Boolean) -> Unit,
    onRename: (NavidromeAccountSummary) -> Unit,
    onRemove: (NavidromeAccountSummary) -> Unit,
    cardShape: AbsoluteSmoothCornerShape,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 12.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.navidrome_accounts_title),
                style = MaterialTheme.typography.titleMedium,
                fontFamily = RoundedSans,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            val addLabel = stringResource(R.string.navidrome_accounts_add_cd)
            FilledTonalButton(
                onClick = { context.startActivity(Intent(context, NavidromeLoginActivity::class.java)) },
                contentPadding = PaddingValues(horizontal = 14.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = addLabel, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.navidrome_accounts_add), fontFamily = RoundedSans)
            }
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(accounts, key = { it.id }, contentType = { "navidrome_account" }) { account ->
                AccountCard(
                    account = account,
                    selected = account.id == selectedAccountId,
                    status = syncStatuses[account.id] ?: NavidromeAccountSyncStatus(),
                    onClick = { onSelect(account.id) },
                    onSetEnabled = { onSetEnabled(account.id, it) },
                    onRename = { onRename(account) },
                    onRemove = { onRemove(account) },
                    shape = cardShape
                )
            }
        }
    }
}

@Composable
private fun AccountCard(
    account: NavidromeAccountSummary,
    selected: Boolean,
    status: NavidromeAccountSyncStatus,
    onClick: () -> Unit,
    onSetEnabled: (Boolean) -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
    shape: AbsoluteSmoothCornerShape
) {
    val colors = MaterialTheme.colorScheme
    Card(
        onClick = onClick,
        modifier = Modifier.width(248.dp),
        shape = shape,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) colors.secondaryContainer else colors.surfaceContainerHigh,
            contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface
        ),
        border = if (selected) BorderStroke(2.dp, colors.secondary) else null
    ) {
        Column(modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = RoundedSans,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = account.serverHost,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = RoundedSans,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(
                    checked = account.enabled,
                    onCheckedChange = onSetEnabled,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                AccountMenu(account = account, onRename = onRename, onRemove = onRemove)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = statusText(account, status),
                style = MaterialTheme.typography.labelMedium,
                fontFamily = RoundedSans,
                color = if (status.error != null && !status.isSyncing && account.enabled) colors.error else colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(end = 12.dp)
            )
        }
    }
}

@Composable
private fun statusText(account: NavidromeAccountSummary, status: NavidromeAccountSyncStatus): String = when {
    !account.enabled -> stringResource(R.string.navidrome_accounts_off)
    status.isSyncing -> status.progress
        ?.let { stringResource(R.string.navidrome_accounts_syncing_percent, (it * 100).toInt()) }
        ?: stringResource(R.string.navidrome_accounts_syncing)
    status.error != null -> status.error
    status.lastSyncTime > 0L -> stringResource(R.string.dash_last_synced_format, formatTimeAgo(status.lastSyncTime))
    else -> stringResource(R.string.navidrome_accounts_never_synced)
}

@Composable
private fun AccountMenu(
    account: NavidromeAccountSummary,
    onRename: () -> Unit,
    onRemove: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    IconButton(onClick = { expanded = true }) {
        Icon(
            Icons.Rounded.MoreVert,
            contentDescription = stringResource(R.string.navidrome_accounts_more_cd, account.displayName)
        )
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.navidrome_accounts_rename)) },
            onClick = {
                expanded = false
                onRename()
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.navidrome_accounts_remove), color = MaterialTheme.colorScheme.error) },
            onClick = {
                expanded = false
                onRemove()
            }
        )
    }
}

/** Renames [account]; an empty name goes back to its default name. */
@Composable
internal fun RenameAccountDialog(
    account: NavidromeAccountSummary,
    onRename: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    var name by rememberSaveable(account.id) { mutableStateOf(account.customName.orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.navidrome_accounts_rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.navidrome_accounts_rename_label)) },
                placeholder = { Text(account.defaultName) },
                supportingText = { Text(stringResource(R.string.navidrome_accounts_rename_hint, account.defaultName)) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done)
            )
        },
        confirmButton = {
            TextButton(onClick = { onRename(name.trim().ifEmpty { null }) }) {
                Text(stringResource(R.string.navidrome_accounts_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/** Confirms removing [account]; only its data goes. */
@Composable
internal fun RemoveAccountDialog(
    account: NavidromeAccountSummary,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.navidrome_accounts_remove_title, account.displayName)) },
        text = { Text(stringResource(R.string.navidrome_accounts_remove_body)) },
        confirmButton = {
            TextButton(onClick = onRemove) {
                Text(stringResource(R.string.navidrome_accounts_remove), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
