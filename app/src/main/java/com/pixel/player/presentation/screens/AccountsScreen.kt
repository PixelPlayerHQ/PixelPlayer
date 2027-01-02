@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.pixel.player.presentation.screens

import com.pixel.player.ui.theme.appCornerShape
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.pixel.player.R
import com.pixel.player.data.listenbrainz.ListenBrainzProfileStats
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.LocalNetworkAccessCard
import com.pixel.player.presentation.components.LocalNetworkPermissionRequest
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.jellyfin.JellyfinDisconnectDialog
import com.pixel.player.presentation.jellyfin.auth.JellyfinLoginActivity
import com.pixel.player.presentation.navidrome.NavidromeServerSummary
import com.pixel.player.presentation.navidrome.auth.NavidromeLoginActivity
import com.pixel.player.presentation.settings.search.ScrollToSettingsHighlight
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.presentation.utils.rememberLoopingPhase
import com.pixel.player.presentation.utils.thereAndBack
import com.pixel.player.presentation.viewmodel.AccountsViewModel
import com.pixel.player.presentation.viewmodel.ExternalAccountUiModel
import com.pixel.player.presentation.viewmodel.ExternalServiceAccount
import com.pixel.player.presentation.viewmodel.ListenBrainzConnectState
import com.pixel.player.presentation.viewmodel.ListenBrainzStatsUiState
import com.pixel.player.presentation.viewmodel.ListenBrainzUiModel
import com.pixel.player.utils.asString
import java.text.NumberFormat
import kotlinx.collections.immutable.ImmutableList
import com.pixel.player.presentation.components.screenContentPadding

private const val LISTENBRAINZ_SETTING_KEY = "item_accounts_listenbrainz"

@Composable
fun AccountsScreen(
    onBackClick: () -> Unit,
    highlightKey: String? = null,
    onOpenNavidromeDashboard: () -> Unit = {},
    onOpenJellyfinDashboard: () -> Unit = {},
    viewModel: AccountsViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val listenBrainzConnectState by viewModel.listenBrainzConnectState.collectAsStateWithLifecycle()
    var showListenBrainzDialog by remember { mutableStateOf(false) }
    var serviceToDisconnect by remember { mutableStateOf<ExternalServiceAccount?>(null) }

    LaunchedEffect(listenBrainzConnectState) {
        if (listenBrainzConnectState == ListenBrainzConnectState.Success) {
            showListenBrainzDialog = false
            viewModel.resetListenBrainzConnectState()
        }
    }

    val lazyListState = rememberLazyListState()

    ScrollToSettingsHighlight(lazyListState) { key ->
        val accounts = uiState.connectedAccounts
        val connectedIndex = accounts.indexOfFirst { it.service == ExternalServiceAccount.LISTENBRAINZ }
        when {
            key != LISTENBRAINZ_SETTING_KEY || uiState.isLoading -> null
            accounts.isEmpty() -> 0
            // One title above the linked accounts, and another above the services still available.
            connectedIndex >= 0 -> connectedIndex + 1
            else -> accounts.size + 2
        }
    }

    val onConnectService: (ExternalServiceAccount) -> Unit = { service ->
        if (service == ExternalServiceAccount.LISTENBRAINZ) {
            showListenBrainzDialog = true
        } else {
            openService(
                context = context,
                service = service,
                onOpenNavidromeDashboard = onOpenNavidromeDashboard,
                onOpenJellyfinDashboard = onOpenJellyfinDashboard,
                preferDashboard = false
            )
        }
    }

    CollapsibleTopBarScreen(
        title = stringResource(R.string.settings_accounts_row_title),
        onBackClick = onBackClick,
        lazyListState = lazyListState
    ) { topBar ->
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(
                topBar = topBar,
                top = 8.dp,
                start = 16.dp,
                end = 16.dp,
                bottom = MiniPlayerHeight + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (uiState.connectedAccounts.isNotEmpty()) {
                item {
                    LocalNetworkAccessCard(modifier = Modifier.padding(bottom = 14.dp))
                    Text(
                        text = stringResource(R.string.presentation_batch_b_accounts_linked_services),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                    )
                }

                items(
                    items = uiState.connectedAccounts,
                    key = { it.service.name },
                    contentType = { "connected_account" }
                ) { account ->
                    ConnectedAccountCard(
                        account = account,
                        onManage = {
                            openService(
                                context = context,
                                service = account.service,
                                onOpenNavidromeDashboard = onOpenNavidromeDashboard,
                                onOpenJellyfinDashboard = onOpenJellyfinDashboard,
                                preferDashboard = true
                            )
                        },
                        onLogout = {
                            // Nothing of the library hangs on ListenBrainz.
                            if (account.service == ExternalServiceAccount.LISTENBRAINZ) {
                                viewModel.logout(account.service)
                            } else {
                                serviceToDisconnect = account.service
                            }
                        },
                        painter = if (account.service == ExternalServiceAccount.JELLYFIN) {
                            painterResource(R.drawable.ic_jellyfin)
                        } else if (account.service == ExternalServiceAccount.NAVIDROME) {
                            painterResource(R.drawable.ic_navidrome_md3)
                        } else null,
                        extraContent = when (account.service) {
                            ExternalServiceAccount.LISTENBRAINZ -> {
                                {
                                    uiState.listenBrainz?.let { listenBrainz ->
                                        ListenBrainzCardExtras(
                                            model = listenBrainz,
                                            onToggleLocal = viewModel::setListenBrainzScrobbleLocal,
                                            onToggleNavidrome = viewModel::setListenBrainzScrobbleNavidrome,
                                            onToggleJellyfin = viewModel::setListenBrainzScrobbleJellyfin,
                                            onToggleYouTube = viewModel::setListenBrainzScrobbleYouTube,
                                            onReconnect = { showListenBrainzDialog = true }
                                        )
                                    }
                                }
                            }
                            ExternalServiceAccount.NAVIDROME -> {
                                {
                                    NavidromeServerSummary(
                                        capabilities = account.serverCapabilities,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                }
                            }
                            ExternalServiceAccount.JELLYFIN -> if (account.needsSignIn) {
                                { SignInAgainNotice(onSignInAgain = { onConnectService(account.service) }) }
                            } else {
                                null
                            }
                        },
                        modifier = Modifier.listenBrainzHighlight(account.service, highlightKey, appCornerShape(28.dp))
                    )
                }

                if (uiState.disconnectedServices.isNotEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.accounts_available_services),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                        )
                    }
                    item {
                        AvailableServicesCard(
                            disconnectedServices = uiState.disconnectedServices,
                            highlightKey = highlightKey,
                            onConnect = onConnectService
                        )
                    }
                }
            } else if (!uiState.isLoading) {
                item {
                    EmptyAccountsCard(
                        disconnectedServices = uiState.disconnectedServices,
                        highlightKey = highlightKey,
                        onConnect = onConnectService
                    )
                }
            }
        }

        when (val service = serviceToDisconnect) {
            ExternalServiceAccount.JELLYFIN -> JellyfinDisconnectDialog(
                onDisconnect = {
                    serviceToDisconnect = null
                    viewModel.logout(service)
                },
                onDismiss = { serviceToDisconnect = null }
            )
            ExternalServiceAccount.NAVIDROME -> NavidromeDisconnectAllDialog(
                onDisconnect = {
                    serviceToDisconnect = null
                    viewModel.logout(service)
                },
                onDismiss = { serviceToDisconnect = null }
            )
            ExternalServiceAccount.LISTENBRAINZ, null -> Unit
        }

        LocalNetworkPermissionRequest(
            isNeeded = listenBrainzConnectState is ListenBrainzConnectState.NeedsLocalNetwork,
            onAnswer = viewModel::onLocalNetworkAnswer
        )
        if (showListenBrainzDialog) {
            ListenBrainzTokenDialog(
                connectState = listenBrainzConnectState,
                initialServerUrl = uiState.listenBrainz?.serverUrl,
                onConnect = viewModel::connectListenBrainz,
                onDismiss = {
                    showListenBrainzDialog = false
                    viewModel.resetListenBrainzConnectState()
                }
            )
        }
    }
}

/** Disconnecting the service removes every server the user added. */
@Composable
private fun NavidromeDisconnectAllDialog(onDisconnect: () -> Unit, onDismiss: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.accounts_navidrome_disconnect_title)) },
        text = { Text(stringResource(R.string.accounts_navidrome_disconnect_body)) },
        confirmButton = {
            TextButton(onClick = onDisconnect) {
                Text(stringResource(R.string.dash_action_disconnect), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun SignInAgainNotice(onSignInAgain: () -> Unit) {
    Surface(
        shape = appCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = stringResource(R.string.jellyfin_session_expired_body),
                style = MaterialTheme.typography.bodySmall
            )
            TextButton(onClick = onSignInAgain) {
                Text(
                    text = stringResource(R.string.jellyfin_sign_in_again),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun StatTile(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = appCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

/** ListenBrainz is the one service settings search lists on its own. */
private fun Modifier.listenBrainzHighlight(
    service: ExternalServiceAccount,
    highlightKey: String?,
    shape: Shape
): Modifier = if (service == ExternalServiceAccount.LISTENBRAINZ) {
    settingHighlight(itemKey = LISTENBRAINZ_SETTING_KEY, highlightKey = highlightKey, shape = shape)
} else {
    this
}

@Composable
private fun ConnectedAccountCard(
    account: ExternalAccountUiModel,
    onManage: () -> Unit,
    onLogout: () -> Unit,
    painter: androidx.compose.ui.graphics.painter.Painter? = null,
    extraContent: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val statusConnected = stringResource(R.string.presentation_batch_b_accounts_status_connected)
    val openService = stringResource(R.string.presentation_batch_b_accounts_open_service)
    val loggingOut = stringResource(R.string.presentation_batch_b_accounts_logging_out)
    val logOut = stringResource(R.string.cd_logout)
    val palette = servicePalette(account.service)

    Card(
        shape = appCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically
) {
    if (account.service == ExternalServiceAccount.NAVIDROME) {
        ServiceIcon(
            service = account.service,
            tint = palette.iconTint,
            modifier = Modifier
                .width(48.dp)
                .height(40.dp)
        )
    } else {
        Surface(
            shape = appCornerShape(16.dp),
            color = palette.iconContainer
        ) {
            if (painter != null) {
                Icon(
                    painter = painter,
                    contentDescription = null,
                    tint = palette.iconTint,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(20.dp)
                )
            } else {
                ServiceIcon(
                    service = account.service,
                    tint = palette.iconTint,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(20.dp)
                )
            }
        }
    }

    Spacer(Modifier.size(12.dp))

    Column(modifier = Modifier.weight(1f)) {
        Text(
            text = account.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = account.accountLabel ?: stringResource(R.string.accounts_connected),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }

    if (!account.needsSignIn) {
        Surface(
            shape = appCornerShape(12.dp),
            color = palette.statusContainer
        ) {
            Text(
                text = statusConnected,
                style = MaterialTheme.typography.labelMedium,
                color = palette.statusTint,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
}

            Surface(
                shape = appCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Sync,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = account.syncedContentLabel.asString(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            extraContent?.invoke()

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f))

            FilledTonalButton(
                onClick = onManage,
                enabled = !account.isLoggingOut,
                shape = appCornerShape(18.dp),
                colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
                    containerColor = palette.primaryActionContainer,
                    contentColor = palette.primaryActionTint,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = openService,
                    fontWeight = FontWeight.SemiBold
                )
            }

            OutlinedButton(
                onClick = onLogout,
                enabled = !account.isLoggingOut,
                shape = appCornerShape(18.dp),
                border = BorderStroke(1.dp, palette.primaryActionTint.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                if (account.isLoggingOut) {
                    LoadingIndicator(
                        modifier = Modifier.size(16.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Logout,
                        contentDescription = null
                    )
                }
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = if (account.isLoggingOut) loggingOut else logOut,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun EmptyAccountsCard(
    disconnectedServices: ImmutableList<ExternalServiceAccount>,
    highlightKey: String?,
    onConnect: (ExternalServiceAccount) -> Unit
) {
    val noLinkedTitle = stringResource(R.string.presentation_batch_b_accounts_no_linked_title)
    val noLinkedBody = stringResource(R.string.presentation_batch_b_accounts_no_linked_body)
    Card(
        shape = appCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = noLinkedTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = noLinkedBody,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            disconnectedServices.forEach { service ->
                ConnectServiceButton(service = service, highlightKey = highlightKey, onConnect = onConnect)
            }
        }
    }
}

private data class ServicePalette(
    val iconContainer: Color,
    val iconTint: Color,
    val statusContainer: Color,
    val statusTint: Color,
    val primaryActionContainer: Color,
    val primaryActionTint: Color
)

@Composable
private fun servicePalette(service: ExternalServiceAccount): ServicePalette {
    return when (service) {
        ExternalServiceAccount.NAVIDROME -> ServicePalette(
            iconContainer = Color.White,
            iconTint = Color.Unspecified,
            statusContainer = Color(0xFFE1F5FE),
            statusTint = Color(0xFF0277BD),
            primaryActionContainer = Color(0xFFE3F2FD),
            primaryActionTint = Color(0xFF1565C0)
        )
        ExternalServiceAccount.JELLYFIN -> ServicePalette(
            iconContainer = Color(0xFF00A4DC),
            iconTint = Color.White,
            statusContainer = Color(0xFFE1F5FE),
            statusTint = Color(0xFF0277BD),
            primaryActionContainer = Color(0xFFE3F2FD),
            primaryActionTint = Color(0xFF1565C0)
        )
        ExternalServiceAccount.LISTENBRAINZ -> ServicePalette(
            iconContainer = Color(0xFFEB743B),
            iconTint = Color.White,
            statusContainer = Color(0xFFFFE8DC),
            statusTint = Color(0xFFA84A17),
            primaryActionContainer = Color(0xFFFFE3D3),
            primaryActionTint = Color(0xFFA84A17)
        )
    }
}

private fun accountIcon(service: ExternalServiceAccount): ImageVector {
    return when (service) {
        ExternalServiceAccount.NAVIDROME -> Icons.Rounded.CloudQueue
        ExternalServiceAccount.JELLYFIN -> Icons.Rounded.CloudQueue
        ExternalServiceAccount.LISTENBRAINZ -> Icons.Rounded.GraphicEq
    }
}

@Composable
private fun ServiceIcon(service: ExternalServiceAccount, tint: Color, modifier: Modifier = Modifier) {
    if (service == ExternalServiceAccount.NAVIDROME) {
        Box(
            modifier = modifier,
            contentAlignment = Alignment.CenterStart
        ) {
            Icon(
                imageVector = ImageVector.vectorResource(id = R.drawable.ic_subsonic),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier
                    .size(32.dp)
            )
            
            Icon(
                imageVector = ImageVector.vectorResource(id = R.drawable.ic_navidrome),
                contentDescription = null,
                tint = Color.Unspecified,
                modifier = Modifier
                    .size(32.dp)
                    .offset(x = 16.dp)
            )
        }
    } else if (service == ExternalServiceAccount.JELLYFIN) {
        Icon(
            painter = painterResource(R.drawable.ic_jellyfin),
            contentDescription = null,
            tint = tint,
            modifier = modifier
        )
    } else {
        Icon(
            imageVector = accountIcon(service),
            contentDescription = null,
            tint = tint,
            modifier = modifier
        )
    }
}

@Composable
private fun serviceDisplayName(service: ExternalServiceAccount): String {
    return when (service) {
        ExternalServiceAccount.NAVIDROME -> stringResource(R.string.navidrome_provider_name)
        ExternalServiceAccount.JELLYFIN -> stringResource(R.string.auth_jellyfin_title)
        ExternalServiceAccount.LISTENBRAINZ -> stringResource(R.string.accounts_listenbrainz_title)
    }
}

private fun openService(
    context: Context,
    service: ExternalServiceAccount,
    onOpenNavidromeDashboard: () -> Unit,
    onOpenJellyfinDashboard: () -> Unit,
    preferDashboard: Boolean
) {
    when (service) {
        ExternalServiceAccount.NAVIDROME -> {
            if (preferDashboard) {
                onOpenNavidromeDashboard()
            } else {
                safeStartActivity(
                    context = context,
                    intent = Intent(context, NavidromeLoginActivity::class.java)
                )
            }
        }
        ExternalServiceAccount.JELLYFIN -> {
            if (preferDashboard) {
                onOpenJellyfinDashboard()
            } else {
                safeStartActivity(
                    context = context,
                    intent = Intent(context, JellyfinLoginActivity::class.java)
                )
            }
        }
        ExternalServiceAccount.LISTENBRAINZ -> {
            safeStartActivity(
                context = context,
                intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://listenbrainz.org"))
            )
        }
    }
}

private fun safeStartActivity(
    context: Context,
    intent: Intent
) {
    runCatching { context.startActivity(intent) }
        .onFailure {
            Toast.makeText(context, context.getString(R.string.accounts_unable_open_screen), Toast.LENGTH_SHORT).show()
        }
}

@Composable
private fun AvailableServicesCard(
    disconnectedServices: ImmutableList<ExternalServiceAccount>,
    highlightKey: String?,
    onConnect: (ExternalServiceAccount) -> Unit
) {
    Card(
        shape = appCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            disconnectedServices.forEach { service ->
                ConnectServiceButton(service = service, highlightKey = highlightKey, onConnect = onConnect)
            }
        }
    }
}

@Composable
private fun ConnectServiceButton(
    service: ExternalServiceAccount,
    highlightKey: String?,
    onConnect: (ExternalServiceAccount) -> Unit
) {
    val connectTemplate = stringResource(R.string.presentation_batch_b_accounts_connect_service)
    FilledTonalButton(
        onClick = { onConnect(service) },
        shape = appCornerShape(18.dp),
        colors = androidx.compose.material3.ButtonDefaults.filledTonalButtonColors(
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .listenBrainzHighlight(service, highlightKey, appCornerShape(18.dp))
    ) {
        when (service) {
            ExternalServiceAccount.JELLYFIN -> Icon(
                painter = painterResource(R.drawable.ic_jellyfin),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            ExternalServiceAccount.NAVIDROME -> Icon(
                painter = painterResource(R.drawable.ic_navidrome_md3),
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            ExternalServiceAccount.LISTENBRAINZ -> Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(modifier = Modifier.size(8.dp))
        Text(
            text = connectTemplate.format(serviceDisplayName(service)),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun ListenBrainzCardExtras(
    model: ListenBrainzUiModel,
    onToggleLocal: (Boolean) -> Unit,
    onToggleNavidrome: (Boolean) -> Unit,
    onToggleJellyfin: (Boolean) -> Unit,
    onToggleYouTube: (Boolean) -> Unit,
    onReconnect: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (model.statsState != ListenBrainzStatsUiState.Unavailable) {
            Crossfade(targetState = model.statsState, label = "listenBrainzStats") { state ->
                when (state) {
                    ListenBrainzStatsUiState.Loading -> ListenBrainzStatsSkeleton()
                    is ListenBrainzStatsUiState.Loaded -> ListenBrainzStatsContent(
                        stats = state.stats,
                        pendingCount = model.pendingCount
                    )
                    ListenBrainzStatsUiState.Unavailable -> {}
                }
            }
        }
        if (model.needsReauth) {
            Surface(
                shape = appCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(
                        text = stringResource(R.string.accounts_listenbrainz_needs_reauth),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    TextButton(onClick = onReconnect) {
                        Text(
                            text = stringResource(R.string.accounts_listenbrainz_reconnect),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        ScrobbleSourceToggleRow(
            label = stringResource(R.string.accounts_listenbrainz_scrobble_local),
            checked = model.scrobbleLocal,
            onCheckedChange = onToggleLocal
        )
        ScrobbleSourceToggleRow(
            label = stringResource(R.string.accounts_listenbrainz_scrobble_navidrome),
            checked = model.scrobbleNavidrome,
            onCheckedChange = onToggleNavidrome
        )
        ScrobbleSourceToggleRow(
            label = stringResource(R.string.accounts_listenbrainz_scrobble_jellyfin),
            checked = model.scrobbleJellyfin,
            onCheckedChange = onToggleJellyfin
        )
        ScrobbleSourceToggleRow(
            label = stringResource(R.string.accounts_listenbrainz_scrobble_youtube),
            checked = model.scrobbleYouTube,
            onCheckedChange = onToggleYouTube
        )
        Text(
            text = stringResource(R.string.accounts_listenbrainz_toggle_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        model.serverUrl?.let { serverUrl ->
            Text(
                text = stringResource(R.string.accounts_listenbrainz_custom_server, serverUrl),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ListenBrainzStatsContent(
    stats: ListenBrainzProfileStats,
    pendingCount: Int
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            stats.listenCount?.let { count ->
                StatTile(
                    title = stringResource(R.string.accounts_listenbrainz_stat_listens),
                    value = NumberFormat.getIntegerInstance().format(count),
                    modifier = Modifier.weight(1f)
                )
            }
            StatTile(
                title = stringResource(R.string.accounts_listenbrainz_stat_queued),
                value = pendingCount.toString(),
                modifier = Modifier.weight(1f)
            )
        }
        if (stats.playingNowAvailable) {
            ListenBrainzNowPlayingRow(
                track = stats.nowPlayingTrack,
                artist = stats.nowPlayingArtist
            )
        }
    }
}

@Composable
private fun ListenBrainzStatsSkeleton() {
    val progress = rememberLoopingPhase(running = true, periodMillis = 1300)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SkeletonBlock(
                progress = progress,
                shape = appCornerShape(18.dp),
                modifier = Modifier.weight(1f).height(70.dp)
            )
            SkeletonBlock(
                progress = progress,
                shape = appCornerShape(18.dp),
                modifier = Modifier.weight(1f).height(70.dp)
            )
        }
        SkeletonBlock(
            progress = progress,
            shape = appCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().height(44.dp)
        )
    }
}

@Composable
private fun SkeletonBlock(
    progress: State<Float>,
    shape: Shape,
    modifier: Modifier = Modifier
) {
    val baseColor = MaterialTheme.colorScheme.surfaceContainerLow
    val highlightColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                drawRect(baseColor)
                val sweepCenter = size.width * (progress.value * 2f - 0.5f)
                val sweepRadius = size.width * 0.35f
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color.Transparent, highlightColor, Color.Transparent),
                        start = Offset(sweepCenter - sweepRadius, 0f),
                        end = Offset(sweepCenter + sweepRadius, size.height)
                    )
                )
            }
    )
}

@Composable
private fun ListenBrainzNowPlayingRow(
    track: String?,
    artist: String?
) {
    val isPlaying = track != null
    val containerColor = if (isPlaying) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val contentColor = if (isPlaying) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = appCornerShape(14.dp),
        color = containerColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val iconModifier = if (isPlaying) {
                val pulse = rememberLoopingPhase(running = true, periodMillis = 1300)
                Modifier.size(16.dp).graphicsLayer {
                    alpha = 0.35f + 0.65f * FastOutSlowInEasing.transform(thereAndBack(pulse.floatValue))
                }
            } else {
                Modifier.size(16.dp)
            }
            Icon(
                imageVector = Icons.Rounded.GraphicEq,
                contentDescription = null,
                tint = contentColor,
                modifier = iconModifier
            )
            Spacer(modifier = Modifier.size(8.dp))
            if (isPlaying) {
                Column {
                    Text(
                        text = stringResource(R.string.accounts_listenbrainz_now_playing_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor
                    )
                    Text(
                        text = if (artist.isNullOrBlank()) {
                            track.orEmpty()
                        } else {
                            stringResource(
                                R.string.accounts_listenbrainz_now_playing_format,
                                track.orEmpty(),
                                artist
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.accounts_listenbrainz_now_playing_idle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor
                )
            }
        }
    }
}

@Composable
private fun ScrobbleSourceToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun ListenBrainzTokenDialog(
    connectState: ListenBrainzConnectState,
    initialServerUrl: String?,
    onConnect: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var token by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf(initialServerUrl.orEmpty()) }
    val failedState = connectState as? ListenBrainzConnectState.Failed

    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.accounts_listenbrainz_token_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.accounts_listenbrainz_token_dialog_body),
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    label = { Text(stringResource(R.string.accounts_listenbrainz_token_hint)) },
                    singleLine = true,
                    isError = failedState != null && !failedState.invalidUrl && !failedState.localNetworkDenied,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text(stringResource(R.string.accounts_listenbrainz_server_hint)) },
                    supportingText = {
                        Text(stringResource(R.string.accounts_listenbrainz_server_supporting))
                    },
                    singleLine = true,
                    isError = failedState?.invalidUrl == true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth()
                )
                if (failedState != null) {
                    Text(
                        text = stringResource(
                            when {
                                failedState.invalidUrl -> R.string.accounts_listenbrainz_invalid_url
                                failedState.localNetworkDenied -> R.string.auth_local_network_permission_denied
                                else -> R.string.accounts_listenbrainz_connect_failed
                            }
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                TextButton(
                    onClick = {
                        safeStartActivity(
                            context = context,
                            intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://listenbrainz.org/settings/"))
                        )
                    }
                ) {
                    Text(stringResource(R.string.accounts_listenbrainz_get_token))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConnect(token, serverUrl) },
                enabled = token.isNotBlank() && connectState != ListenBrainzConnectState.Connecting
            ) {
                if (connectState == ListenBrainzConnectState.Connecting) {
                    LoadingIndicator(modifier = Modifier.size(16.dp))
                } else {
                    Text(stringResource(R.string.accounts_listenbrainz_connect))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
