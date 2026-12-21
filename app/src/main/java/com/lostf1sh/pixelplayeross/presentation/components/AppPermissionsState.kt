package com.lostf1sh.pixelplayeross.presentation.components

import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect

@Stable
data class AppPermissionItem(
    val permission: String,
    val isGranted: Boolean
)

@Stable
class AppMultiplePermissionsState internal constructor(
    private val permissionsList: List<String>,
    initialGrants: Map<String, Boolean>,
    private val launchRequest: (Array<String>) -> Unit
) {
    private var grantsMap by mutableStateOf(initialGrants)

    val permissions: List<AppPermissionItem>
        get() = permissionsList.map { perm ->
            AppPermissionItem(permission = perm, isGranted = grantsMap[perm] == true)
        }

    val allPermissionsGranted: Boolean
        get() = permissionsList.all { perm -> grantsMap[perm] == true }

    fun launchMultiplePermissionRequest() {
        if (permissionsList.isNotEmpty()) {
            launchRequest(permissionsList.toTypedArray())
        }
    }

    internal fun updateFromResults(results: Map<String, Boolean>) {
        if (results.isEmpty()) return
        val updated = HashMap(grantsMap)
        updated.putAll(results)
        grantsMap = updated
    }

    internal fun refresh(context: Context) {
        val current = permissionsList.associateWith { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
        if (current != grantsMap) {
            grantsMap = current
        }
    }
}

/**
 * Lightweight AndroidX replacement for deprecated `accompanist-permissions`
 * `rememberMultiplePermissionsState`, automatically refreshing grants on `ON_RESUME`.
 */
@Composable
fun rememberAppMultiplePermissionsState(
    permissions: List<String>,
    onPermissionsResult: (Map<String, Boolean>) -> Unit = {}
): AppMultiplePermissionsState {
    val context = LocalContext.current
    val currentCallback by rememberUpdatedState(onPermissionsResult)

    var launcherRef by remember { mutableStateOf<((Array<String>) -> Unit)?>(null) }

    val state = remember(permissions) {
        val initial = permissions.associateWith { perm ->
            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
        }
        AppMultiplePermissionsState(
            permissionsList = permissions,
            initialGrants = initial,
            launchRequest = { perms -> launcherRef?.invoke(perms) }
        )
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        state.updateFromResults(results)
        currentCallback(results)
    }
    launcherRef = { perms -> launcher.launch(perms) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        state.refresh(context)
    }

    return state
}
