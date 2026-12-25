package com.pixel.player.presentation.components

import com.pixel.player.ui.theme.appCornerShape
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.stream.LocalNetworkAccess
import com.pixel.player.presentation.screens.needsSystemSettings
import com.pixel.player.presentation.viewmodel.LocalNetworkAccessViewModel

/** Asks for the local network permission whenever [isNeeded] turns true. */
@Composable
fun LocalNetworkPermissionRequest(isNeeded: Boolean, onAnswer: (granted: Boolean) -> Unit) {
    // Survives a rotation under the system dialog, which must not ask a second time.
    var isAsking by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        isAsking = false
        onAnswer(granted)
    }
    LaunchedEffect(isNeeded) {
        if (isNeeded && !isAsking) {
            isAsking = true
            launcher.launch(LocalNetworkAccess.PERMISSION)
        }
    }
}

/**
 * Explains why the servers on the local network don't answer and asks for the permission they
 * need, or opens its system settings once Android no longer shows the dialog. Shows nothing when
 * no saved server needs it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LocalNetworkAccessCard(
    modifier: Modifier = Modifier,
    viewModel: LocalNetworkAccessViewModel = hiltViewModel()
) {
    val isMissing by viewModel.isMissing.collectAsStateWithLifecycle()
    // Back from the permission dialog or the system settings.
    LifecycleResumeEffect(viewModel) {
        viewModel.recheck()
        onPauseOrDispose { }
    }
    if (!isMissing) return

    val activity = LocalActivity.current
    // The button changes rather than opening the settings at once: closing the dialog without an
    // answer looks the same as Android not showing it any more.
    var opensSettings by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        opensSettings = needsSystemSettings(
            granted,
            canAskAgain = activity?.shouldShowRequestPermissionRationale(LocalNetworkAccess.PERMISSION) == true
        )
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = appCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.auth_local_network_permission_denied),
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    if (opensSettings) {
                        activity?.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                "package:${activity.packageName}".toUri()
                            )
                        )
                    } else {
                        launcher.launch(LocalNetworkAccess.PERMISSION)
                    }
                },
                shapes = ButtonDefaults.shapes()
            ) {
                Text(
                    stringResource(
                        if (opensSettings) R.string.setup_open_settings else R.string.grant_permission_button
                    )
                )
            }
        }
    }
}
