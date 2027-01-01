package com.pixel.player.presentation.youtube

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pixel.player.R
import com.pixel.player.data.youtube.YouTubeAccount
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeAudioQuality
import com.pixel.player.data.youtube.YouTubeDataUsage
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.di.AppScope
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.presentation.components.AppAlertDialog
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.screens.ExpressiveSettingsGroup
import com.pixel.player.presentation.screens.SettingsItem
import com.pixel.player.presentation.screens.SettingsSection
import com.pixel.player.presentation.screens.SwitchSettingItem
import com.pixel.player.presentation.screens.ThemeSelectorItem
import com.pixel.player.presentation.settings.search.ScrollToSettingsHighlight
import com.pixel.player.presentation.settings.search.settingHighlight
import com.pixel.player.ui.theme.SegmentedRowCorner
import com.pixel.player.ui.theme.SegmentedRowGap
import com.pixel.player.ui.theme.appCornerShape
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Settings search keys of the rows. */
object YouTubeMusicSettingKeys {
    const val ENABLED = "item_youtube_music_enabled"
    const val ACCOUNT = "item_youtube_music_account"
    const val OWN_FILES = "item_youtube_music_own_files"
    const val QUALITY = "item_youtube_music_quality"
}

data class YouTubeMusicSettings(
    val isEnabled: Boolean,
    val prefersOwnFiles: Boolean,
    val stationsFromHistory: Boolean,
    val wifiQuality: YouTubeAudioQuality,
    val mobileQuality: YouTubeAudioQuality,
)

/** [account] is null while nobody is signed in. */
@Immutable
data class YouTubeAccountStatus(val account: YouTubeAccount?)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class YouTubeMusicSettingsViewModel @Inject constructor(
    private val preferences: YouTubeMusicPreferences,
    private val accounts: Lazy<YouTubeAccounts>,
    private val signInTraces: Lazy<YouTubeSignInTraces>,
    @AppScope private val appScope: CoroutineScope,
    dispatchers: DispatcherProvider,
) : ViewModel() {
    /** Null until the settings are read, so no switch jumps when they are. */
    val settings: StateFlow<YouTubeMusicSettings?> = combine(
        preferences.enabled,
        preferences.preferOwnFiles,
        preferences.stationsFromHistory,
        preferences.wifiQuality,
        preferences.mobileQuality,
        ::YouTubeMusicSettings
    ).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Null while it is not known, and while the beta is off. */
    val accountStatus: StateFlow<YouTubeAccountStatus?> = preferences.enabled
        .flatMapLatest { isOn -> if (isOn) accounts.get().account.map(::YouTubeAccountStatus) else flowOf(null) }
        .flowOn(dispatchers.io)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, replayExpirationMillis = 0), null)

    val usage: StateFlow<YouTubeDataUsage?> = preferences.monthlyUsage
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setEnabled(enabled: Boolean) = edit { setEnabled(enabled) }
    fun setPreferOwnFiles(prefer: Boolean) = edit { setPreferOwnFiles(prefer) }
    fun setStationsFromHistory(enabled: Boolean) = edit { setStationsFromHistory(enabled) }
    fun setWifiQuality(quality: YouTubeAudioQuality) = edit { setWifiQuality(quality) }
    fun setMobileQuality(quality: YouTubeAudioQuality) = edit { setMobileQuality(quality) }

    /** Finishes even if the screen is closed right away. */
    fun signOut() {
        appScope.launch {
            accounts.get().signOut()
            signInTraces.get().clear()
        }
    }

    private fun edit(change: suspend YouTubeMusicPreferences.() -> Unit) {
        viewModelScope.launch { preferences.change() }
    }
}

@Composable
fun YouTubeMusicSettingsScreen(
    onBack: () -> Unit,
    onSignIn: () -> Unit,
    highlightKey: String? = null,
    viewModel: YouTubeMusicSettingsViewModel = hiltViewModel(),
) {
    val settings = viewModel.settings.collectAsStateWithLifecycle().value
    val usage by viewModel.usage.collectAsStateWithLifecycle()
    val accountStatus by viewModel.accountStatus.collectAsStateWithLifecycle()
    val lazyListState = rememberLazyListState()
    ScrollToSettingsHighlight(lazyListState) { key ->
        when (key) {
            YouTubeMusicSettingKeys.ENABLED -> 0
            YouTubeMusicSettingKeys.ACCOUNT -> 1
            YouTubeMusicSettingKeys.OWN_FILES -> 2
            YouTubeMusicSettingKeys.QUALITY -> 3
            else -> null
        }.takeIf { settings != null }
    }

    CollapsibleTopBarScreen(
        title = stringResource(R.string.youtube_music),
        onBackClick = onBack,
        lazyListState = lazyListState
    ) { topBar ->
        if (settings == null) return@CollapsibleTopBarScreen
        LazyColumn(
            state = lazyListState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = screenContentPadding(
                topBar = topBar,
                top = 8.dp,
                bottom = MiniPlayerHeight +
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 16.dp
            )
        ) {
            item(key = "enabled", contentType = "section") {
                SettingsSection(title = stringResource(R.string.youtube_beta_badge), icon = {}) {
                    ExpressiveSettingsGroup {
                        SwitchSettingItem(
                            title = stringResource(R.string.youtube_settings_enable),
                            subtitle = stringResource(R.string.youtube_settings_enable_subtitle),
                            checked = settings.isEnabled,
                            onCheckedChange = viewModel::setEnabled,
                            leadingIcon = {
                                Icon(
                                    painterResource(R.drawable.ic_youtube_music),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            modifier = Modifier.settingHighlight(YouTubeMusicSettingKeys.ENABLED, highlightKey)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.youtube_settings_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp)
                )
            }
            if (settings.isEnabled) {
                item(key = "account", contentType = "section") {
                    SettingsSection(title = stringResource(R.string.youtube_account_section), icon = {}) {
                        AccountRows(
                            status = accountStatus,
                            onSignIn = onSignIn,
                            onSignOut = viewModel::signOut,
                            modifier = Modifier.settingHighlight(YouTubeMusicSettingKeys.ACCOUNT, highlightKey)
                        )
                    }
                }
                item(key = "listening", contentType = "section") {
                    SettingsSection(title = stringResource(R.string.youtube_settings_listening), icon = {}) {
                        ExpressiveSettingsGroup {
                            SwitchSettingItem(
                                title = stringResource(R.string.youtube_settings_own_files),
                                subtitle = stringResource(R.string.youtube_settings_own_files_subtitle),
                                checked = settings.prefersOwnFiles,
                                onCheckedChange = viewModel::setPreferOwnFiles,
                                leadingIcon = { RowIcon(Icons.Rounded.PhoneAndroid) },
                                modifier = Modifier.settingHighlight(YouTubeMusicSettingKeys.OWN_FILES, highlightKey)
                            )
                            Spacer(Modifier.height(SegmentedRowGap))
                            SwitchSettingItem(
                                title = stringResource(R.string.youtube_settings_stations),
                                subtitle = stringResource(R.string.youtube_settings_stations_subtitle),
                                checked = settings.stationsFromHistory,
                                onCheckedChange = viewModel::setStationsFromHistory,
                                leadingIcon = { RowIcon(Icons.Rounded.History) }
                            )
                        }
                    }
                }
                item(key = "quality", contentType = "section") {
                    SettingsSection(title = stringResource(R.string.youtube_settings_quality), icon = {}) {
                        ExpressiveSettingsGroup {
                            QualityRow(
                                label = stringResource(R.string.youtube_settings_quality_wifi),
                                icon = Icons.Rounded.Wifi,
                                selected = settings.wifiQuality,
                                onSelect = viewModel::setWifiQuality,
                                modifier = Modifier.settingHighlight(YouTubeMusicSettingKeys.QUALITY, highlightKey)
                            )
                            Spacer(Modifier.height(SegmentedRowGap))
                            QualityRow(
                                label = stringResource(R.string.youtube_settings_quality_mobile),
                                icon = Icons.Rounded.SignalCellularAlt,
                                selected = settings.mobileQuality,
                                onSelect = viewModel::setMobileQuality
                            )
                        }
                    }
                }
                item(key = "usage", contentType = "section") {
                    SettingsSection(title = stringResource(R.string.youtube_settings_data), icon = {}) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            UsageTile(
                                label = stringResource(R.string.youtube_settings_data_wifi),
                                bytes = usage?.wifiBytes,
                                modifier = Modifier.weight(1f)
                            )
                            UsageTile(
                                label = stringResource(R.string.youtube_settings_data_mobile),
                                bytes = usage?.mobileBytes,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** [modifier] is for the first row. */
@Composable
private fun AccountRows(
    status: YouTubeAccountStatus?,
    onSignIn: () -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isAskingToSignOut by rememberSaveable { mutableStateOf(false) }
    val account = status?.account
    ExpressiveSettingsGroup {
        when {
            // Holds the place of a row for the moment it takes to read the account.
            status == null -> Spacer(Modifier.height(72.dp))
            account == null -> SettingsItem(
                title = stringResource(R.string.youtube_account_sign_in),
                subtitle = stringResource(R.string.youtube_account_sign_in_subtitle),
                leadingIcon = { RowIcon(Icons.Rounded.AccountCircle) },
                trailingIcon = { OpenIcon() },
                modifier = modifier,
                onClick = onSignIn
            )
            else -> {
                YouTubeAccountRow(
                    name = account.name,
                    supportingText = if (account.isExpired) {
                        stringResource(R.string.youtube_account_expired)
                    } else {
                        account.handle
                    },
                    avatarUrl = account.avatarUrl,
                    supportingColor = if (account.isExpired) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = modifier
                )
                if (account.isExpired) {
                    Spacer(Modifier.height(SegmentedRowGap))
                    SettingsItem(
                        title = stringResource(R.string.youtube_account_sign_in_again),
                        subtitle = stringResource(R.string.youtube_account_sign_in_again_subtitle),
                        leadingIcon = { RowIcon(Icons.Rounded.AccountCircle) },
                        trailingIcon = { OpenIcon() },
                        onClick = onSignIn
                    )
                }
                Spacer(Modifier.height(SegmentedRowGap))
                SettingsItem(
                    title = stringResource(R.string.youtube_account_sign_out),
                    subtitle = stringResource(R.string.youtube_account_sign_out_subtitle),
                    leadingIcon = { RowIcon(Icons.AutoMirrored.Rounded.Logout) },
                    onClick = { isAskingToSignOut = true }
                )
            }
        }
    }
    if (isAskingToSignOut && account != null) {
        AppAlertDialog(
            onDismissRequest = { isAskingToSignOut = false },
            title = { Text(stringResource(R.string.youtube_account_sign_out_title)) },
            text = { Text(stringResource(R.string.youtube_account_sign_out_message)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        isAskingToSignOut = false
                        onSignOut()
                    }
                ) { Text(stringResource(R.string.youtube_account_sign_out)) }
            },
            dismissButton = {
                TextButton(onClick = { isAskingToSignOut = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
}

@Composable
private fun OpenIcon() {
    Icon(
        Icons.AutoMirrored.Rounded.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun RowIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
}

@Composable
private fun QualityRow(
    label: String,
    icon: ImageVector,
    selected: YouTubeAudioQuality,
    onSelect: (YouTubeAudioQuality) -> Unit,
    modifier: Modifier = Modifier,
) {
    val descriptions = linkedMapOf(
        YouTubeAudioQuality.LOW.name to stringResource(R.string.youtube_quality_low_description),
        YouTubeAudioQuality.MEDIUM.name to stringResource(R.string.youtube_quality_medium_description),
        YouTubeAudioQuality.HIGH.name to stringResource(R.string.youtube_quality_high_description)
    )
    ThemeSelectorItem(
        label = label,
        description = descriptions.getValue(selected.name),
        options = linkedMapOf(
            YouTubeAudioQuality.LOW.name to stringResource(R.string.youtube_quality_low),
            YouTubeAudioQuality.MEDIUM.name to stringResource(R.string.youtube_quality_medium),
            YouTubeAudioQuality.HIGH.name to stringResource(R.string.youtube_quality_high)
        ),
        optionDescriptions = descriptions,
        selectedKey = selected.name,
        onSelectionChanged = { onSelect(YouTubeAudioQuality.valueOf(it)) },
        leadingIcon = { RowIcon(icon) },
        modifier = modifier
    )
}

@Composable
private fun UsageTile(label: String, bytes: Long?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Surface(
        shape = appCornerShape(SegmentedRowCorner * 2),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (bytes == null) "" else Formatter.formatShortFileSize(context, bytes),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
