package com.pixel.player.pista

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.util.UnstableApi
import androidx.navigation.NavController
import com.pixel.player.R
import com.pixel.player.data.model.LibraryTabId
import com.pixel.player.presentation.components.LocalMaterialTheme
import com.pixel.player.presentation.components.MiniPlayerHeight
import com.pixel.player.presentation.components.player.PlayerSleepTimerSheet
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.navigation.navigateToTopLevelSafely
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.launch

/** Everything that has no tab of its own. */
@OptIn(UnstableApi::class)
@Composable
fun MoreScreen(navController: NavController, playerViewModel: PlayerViewModel, paddingValues: PaddingValues) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isTimerOpen by remember { mutableStateOf(false) }
    val iconPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val message = if (HomeIcon.add(context, uri)) R.string.more_icon_added else R.string.more_icon_failed
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    fun openFavorites() {
        val index = playerViewModel.libraryTabsFlow.value.indexOf(LibraryTabId.LIKED.storageKey)
        if (index >= 0) playerViewModel.onLibraryTabSelected(index)
        navController.navigateToTopLevelSafely(Screen.Library.route)
    }

    if (isTimerOpen) {
        CompositionLocalProvider(LocalMaterialTheme provides MaterialTheme.colorScheme) {
            PlayerSleepTimerSheet(playerViewModel, onDismiss = { isTimerOpen = false })
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 20.dp,
                end = 20.dp,
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 16.dp,
                bottom = paddingValues.calculateBottomPadding() + MiniPlayerHeight + 24.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(R.string.tab_more), fontFamily = PistaTitleFont, fontSize = 30.sp, color = MaterialTheme.colorScheme.onBackground)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(R.drawable.pista_history, stringResource(R.string.more_history), Modifier.weight(1f)) {
                navController.navigateSafely(Screen.RecentlyPlayed.route)
            }
            Tile(R.drawable.rounded_favorite_24, stringResource(R.string.more_favorites), Modifier.weight(1f), ::openFavorites)
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile(R.drawable.pista_stats, stringResource(R.string.more_stats), Modifier.weight(1f)) {
                navController.navigateSafely(Screen.Stats.createRoute())
            }
            Tile(R.drawable.pista_radio, stringResource(R.string.more_radio), Modifier.weight(1f)) {
                navController.navigateSafely(Screen.Radio.route)
            }
        }
        PistaRow(R.drawable.pista_lock, stringResource(R.string.vault_title)) { navController.navigateSafely(Screen.Vault.route) }
        PistaRow(R.drawable.pista_star, stringResource(R.string.more_mixes)) { navController.navigateSafely(Screen.Home.route) }
        PistaRow(R.drawable.pista_equalizer, stringResource(R.string.more_equalizer)) {
            navController.navigateSafely(Screen.Equalizer.createRoute())
        }
        PistaRow(R.drawable.rounded_timer_24, stringResource(R.string.more_timer)) { isTimerOpen = true }
        PistaRow(R.drawable.pista_palette, stringResource(R.string.colors_title), stringResource(R.string.more_colors_detail)) {
            navController.navigateSafely(Screen.Colors.route)
        }
        PistaRow(R.drawable.pista_controls, stringResource(R.string.controls_title), stringResource(R.string.more_controls_detail)) {
            navController.navigateSafely(Screen.MusicControls.route)
        }
        PistaRow(R.drawable.pista_collage, stringResource(R.string.more_covers)) {
            navController.navigateSafely(Screen.CollageSettings.createRoute())
        }
        PistaRow(R.drawable.pista_image, stringResource(R.string.more_icon), stringResource(R.string.more_icon_detail)) {
            iconPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        PistaRow(R.drawable.rounded_settings_24, stringResource(R.string.more_settings)) { navController.navigateSafely(Screen.Settings.route) }
        PistaRow(R.drawable.pista_info, stringResource(R.string.more_about)) { navController.navigateSafely(Screen.About.route) }
    }
}

@Composable
private fun Tile(icon: Int, text: String, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(painterResource(icon), null, Modifier.size(28.dp), MaterialTheme.colorScheme.primary)
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
    }
}
