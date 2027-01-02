package com.pixel.player.presentation.youtube

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.youtube.YouTubeChannel
import com.pixel.player.presentation.components.CollapsibleTopBarScreen
import com.pixel.player.presentation.components.PlayerSheetAwareBackHandler
import com.pixel.player.presentation.components.SmartImage
import com.pixel.player.presentation.components.expressive.ExpressiveEmptyState
import com.pixel.player.presentation.components.miniPlayerClearance
import com.pixel.player.presentation.components.pressMorphClip
import com.pixel.player.presentation.components.rememberArtworkTargetSize
import com.pixel.player.presentation.components.screenContentPadding
import com.pixel.player.presentation.screens.ExpressiveSettingsGroup
import com.pixel.player.presentation.screens.SettingsSection
import com.pixel.player.presentation.screens.SettingsTextSpacing
import com.pixel.player.presentation.screens.settingsSubtitleStyle
import com.pixel.player.presentation.screens.settingsTitleStyle
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.ui.theme.SegmentedRowCorner
import com.pixel.player.ui.theme.SegmentedRowGap
import kotlinx.collections.immutable.ImmutableList

/** Opens [YouTubeSignInScreen] from wherever a page needs the account. */
val LocalOpenYouTubeSignIn = staticCompositionLocalOf<() -> Unit> { error("No navigation around this page") }

/** The optional sign-in: what it is for, Google's page, and the choice of a channel. */
@Composable
fun YouTubeSignInScreen(
    playerViewModel: PlayerViewModel,
    onBack: () -> Unit,
    viewModel: YouTubeSignInViewModel = hiltViewModel(),
) {
    val step by viewModel.step.collectAsStateWithLifecycle()
    val resources = LocalResources.current
    val currentOnBack by rememberUpdatedState(onBack)

    val done = step as? YouTubeSignInStep.Done
    val isOver = done != null || step == YouTubeSignInStep.TurnedOff
    LaunchedEffect(isOver) {
        if (!isOver) return@LaunchedEffect
        if (done != null) playerViewModel.sendToast(resources.getString(R.string.youtube_sign_in_done, done.name))
        currentOnBack()
    }

    if (step == YouTubeSignInStep.Page) {
        YouTubeSignInPage(viewModel, playerViewModel)
        return
    }

    val isUnderWay = step != YouTubeSignInStep.Intro && !isOver
    PlayerSheetAwareBackHandler(
        coordinator = playerViewModel.playerSheetBackCoordinator,
        enabled = isUnderWay,
        onBack = viewModel::cancel
    )
    val lazyListState = rememberLazyListState()
    CollapsibleTopBarScreen(
        title = stringResource(
            if (step is YouTubeSignInStep.ChooseChannel) {
                R.string.youtube_sign_in_channel_title
            } else {
                R.string.youtube_account_sign_in
            }
        ),
        onBackClick = { if (isUnderWay) viewModel.cancel() else onBack() },
        lazyListState = lazyListState
    ) { topBar ->
        val contentPadding = screenContentPadding(topBar = topBar, top = 8.dp, bottom = miniPlayerClearance())
        when (val shown = step) {
            is YouTubeSignInStep.Failed -> FailedStep(
                failure = shown.failure,
                onRetry = viewModel::retry,
                modifier = Modifier.padding(contentPadding)
            )
            YouTubeSignInStep.Waiting,
            YouTubeSignInStep.Page,
            YouTubeSignInStep.TurnedOff,
            is YouTubeSignInStep.Done -> SignInWaiting(Modifier.padding(contentPadding))
            YouTubeSignInStep.Intro, is YouTubeSignInStep.ChooseChannel -> LazyColumn(
                state = lazyListState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = contentPadding
            ) {
                if (shown is YouTubeSignInStep.ChooseChannel) {
                    channels(shown.channels, viewModel::choose)
                } else {
                    intro(viewModel::openPage)
                }
            }
        }
    }
}

private fun LazyListScope.intro(onContinue: () -> Unit) {
    item(key = "brings", contentType = "section") {
        SettingsSection(title = stringResource(R.string.youtube_sign_in_brings), icon = {}) {
            ExpressiveSettingsGroup {
                FactRow(
                    icon = Icons.Rounded.LibraryMusic,
                    title = stringResource(R.string.youtube_sign_in_library),
                    text = stringResource(R.string.youtube_sign_in_library_text)
                )
                Spacer(Modifier.height(SegmentedRowGap))
                FactRow(
                    icon = Icons.Rounded.AutoAwesome,
                    title = stringResource(R.string.youtube_sign_in_recommendations),
                    text = stringResource(R.string.youtube_sign_in_recommendations_text)
                )
            }
        }
    }
    item(key = "promises", contentType = "section") {
        SettingsSection(title = stringResource(R.string.youtube_sign_in_promises), icon = {}) {
            ExpressiveSettingsGroup {
                FactRow(
                    icon = Icons.Rounded.Visibility,
                    title = stringResource(R.string.youtube_sign_in_reads),
                    text = stringResource(R.string.youtube_sign_in_reads_text)
                )
                Spacer(Modifier.height(SegmentedRowGap))
                FactRow(
                    icon = Icons.Rounded.Headphones,
                    title = stringResource(R.string.youtube_sign_in_streams),
                    text = stringResource(R.string.youtube_sign_in_streams_text)
                )
                Spacer(Modifier.height(SegmentedRowGap))
                FactRow(
                    icon = Icons.Rounded.Lock,
                    title = stringResource(R.string.youtube_sign_in_encrypted),
                    text = stringResource(R.string.youtube_sign_in_encrypted_text)
                )
            }
        }
    }
    item(key = "continue", contentType = "button") {
        Button(
            onClick = onContinue,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).heightIn(min = 56.dp)
        ) {
            Text(stringResource(R.string.youtube_sign_in_continue), style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun LazyListScope.channels(channels: ImmutableList<YouTubeChannel>, onChoose: (YouTubeChannel) -> Unit) {
    item(key = "question", contentType = "text") {
        Text(
            text = stringResource(R.string.youtube_sign_in_channel_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp)
        )
    }
    items(channels, key = { it.pageId ?: "own" }, contentType = { "channel" }) { channel ->
        YouTubeAccountRow(
            name = channel.name,
            supportingText = channel.handle,
            avatarUrl = channel.avatarUrl,
            onClick = { onChoose(channel) },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = SegmentedRowGap / 2)
        )
    }
}

/** An account or one of its channels. A row that only tells has no [onClick]. */
@Composable
internal fun YouTubeAccountRow(
    name: String,
    supportingText: String?,
    avatarUrl: String?,
    modifier: Modifier = Modifier,
    supportingColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: (() -> Unit)? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
            .fillMaxWidth()
            .pressMorphClip(interactionSource)
            .then(
                if (onClick == null) {
                    Modifier
                } else {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = LocalIndication.current,
                        onClick = onClick
                    )
                }
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (avatarUrl == null) {
                Icon(
                    imageVector = Icons.Rounded.AccountCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(AvatarSize)
                )
            } else {
                SmartImage(
                    model = avatarUrl,
                    contentDescription = null,
                    shape = CircleShape,
                    targetSize = rememberArtworkTargetSize(AvatarSize),
                    modifier = Modifier.size(AvatarSize)
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(SettingsTextSpacing)) {
                Text(
                    text = name,
                    style = settingsTitleStyle(),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (supportingText != null) {
                    Text(
                        text = supportingText,
                        style = settingsSubtitleStyle(),
                        color = supportingColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun FactRow(icon: ImageVector, title: String, text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(SegmentedRowCorner))
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(SettingsTextSpacing)) {
                Text(title, style = settingsTitleStyle(), color = MaterialTheme.colorScheme.onSurface)
                Text(text, style = settingsSubtitleStyle(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SignInWaiting(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ContainedLoadingIndicator()
        Text(
            text = stringResource(R.string.youtube_sign_in_waiting),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FailedStep(failure: YouTubeSignInFailure, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize().padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        ExpressiveEmptyState(
            icon = rememberVectorPainter(
                when (failure) {
                    YouTubeSignInFailure.OFFLINE -> Icons.Rounded.WifiOff
                    YouTubeSignInFailure.BLOCKED -> Icons.Rounded.Block
                    YouTubeSignInFailure.NO_WEB_VIEW, YouTubeSignInFailure.CHANGED -> Icons.Rounded.SystemUpdate
                    YouTubeSignInFailure.NOT_SAVED -> Icons.Rounded.Lock
                    YouTubeSignInFailure.UNFINISHED, YouTubeSignInFailure.REFUSED -> Icons.Rounded.AccountCircle
                }
            ),
            title = stringResource(failure.titleRes),
            body = stringResource(failure.messageRes),
            actionLabel = stringResource(R.string.youtube_retry),
            onAction = onRetry
        )
    }
}

private val AvatarSize = 40.dp
