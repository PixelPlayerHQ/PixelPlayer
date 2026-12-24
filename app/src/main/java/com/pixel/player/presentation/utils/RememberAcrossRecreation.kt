package com.pixel.player.presentation.utils

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class RecreationViewModel @Inject constructor() : ViewModel() {
    internal val values = HashMap<String, Any>()
}

/**
 * [remember] for state that is too big for a `Bundle` and must not get lost when the activity is
 * recreated, for example by a new language or font size. As with [remember], it is gone once the
 * screen has left. [key] names the value among those of the same screen.
 */
@Composable
internal fun <T : Any> rememberAcrossRecreation(key: String, create: () -> T): T {
    val activity = LocalActivity.current
    val values = hiltViewModel<RecreationViewModel>().values
    @Suppress("UNCHECKED_CAST")
    val value = remember(values, key) { values.getOrPut(key, create) as T }
    DisposableEffect(values, key) {
        onDispose {
            if (activity?.isChangingConfigurations != true) values.remove(key)
        }
    }
    return value
}
