package com.pixel.player.presentation.equalizer

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SurroundSound
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pixel.player.R
import com.pixel.player.data.preferences.SurroundDownmixLevel
import com.pixel.player.data.preferences.SurroundDownmixPreferences
import com.pixel.player.presentation.screens.ThemeSelectorItem
import com.pixel.player.presentation.settings.search.settingHighlight
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SurroundDownmixViewModel @Inject constructor(
    private val preferences: SurroundDownmixPreferences
) : ViewModel() {
    val level: StateFlow<SurroundDownmixLevel> = preferences.level

    fun setLevel(level: SurroundDownmixLevel) {
        viewModelScope.launch { preferences.setLevel(level) }
    }
}

/** The row for the level of surround songs in stereo, to be placed in a settings group. */
@Composable
fun SurroundDownmixSettings(highlightKey: String? = null) {
    val viewModel: SurroundDownmixViewModel = hiltViewModel()
    val level by viewModel.level.collectAsStateWithLifecycle()

    ThemeSelectorItem(
        label = stringResource(R.string.surround_downmix_title),
        description = stringResource(R.string.surround_downmix_desc),
        options = mapOf(
            SurroundDownmixLevel.CLIP_SAFE.storageKey to stringResource(R.string.surround_downmix_clip_safe),
            SurroundDownmixLevel.BALANCED.storageKey to stringResource(R.string.surround_downmix_balanced),
            SurroundDownmixLevel.FULL.storageKey to stringResource(R.string.surround_downmix_full)
        ),
        optionDescriptions = mapOf(
            SurroundDownmixLevel.CLIP_SAFE.storageKey to stringResource(R.string.surround_downmix_clip_safe_desc),
            SurroundDownmixLevel.BALANCED.storageKey to stringResource(R.string.surround_downmix_balanced_desc),
            SurroundDownmixLevel.FULL.storageKey to stringResource(R.string.surround_downmix_full_desc)
        ),
        selectedKey = level.storageKey,
        onSelectionChanged = { viewModel.setLevel(SurroundDownmixLevel.fromStorageKey(it)) },
        leadingIcon = { Icon(Icons.Rounded.SurroundSound, null, tint = MaterialTheme.colorScheme.secondary) },
        modifier = Modifier.settingHighlight("item_playback_surround_downmix", highlightKey)
    )
}
