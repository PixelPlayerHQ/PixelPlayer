package com.pixel.player

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import com.pixel.player.presentation.viewmodel.ExternalFileState
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import com.pixel.player.presentation.components.external.ExternalPlayerOverlay
import com.pixel.player.ui.theme.SavedPixelPlayerTheme
import android.content.Intent.EXTRA_STREAM
import androidx.media3.common.util.UnstableApi
import com.pixel.player.data.preferences.ThemePreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@androidx.annotation.OptIn(UnstableApi::class)
@AndroidEntryPoint
class ExternalPlayerActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.pixel.player.utils.InterfaceScale.wrapActivityContext(newBase))
    }

    private val playerViewModel: PlayerViewModel by viewModels()
    @Inject
    lateinit var themePreferencesRepository: ThemePreferencesRepository
    @Inject
    lateinit var userPreferencesRepository: UserPreferencesRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        super.onCreate(savedInstanceState)

        setContent {
            SavedPixelPlayerTheme(themePreferencesRepository, userPreferencesRepository) {
                ExternalPlayerOverlay(
                    playerViewModel = playerViewModel,
                    onDismiss = { finish() },
                    onOpenFullPlayer = { openFullPlayer() }
                )
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    playerViewModel.toastEvents.collect { message ->
                        Toast.makeText(this@ExternalPlayerActivity, message, Toast.LENGTH_SHORT).show()
                    }
                }
                playerViewModel.externalFileState.first { it == ExternalFileState.Failed }
                finish()
            }
        }

        if (intent.isNewRequest(savedInstanceState)) {
            handleIntent(intent)
        } else {
            // The file is not opened again: the card shows the restored queue, if there is one.
            playerViewModel.connectToSession()
        }
    }

    /** The view model outlives this call for a while, long enough for the song to start. */
    override fun finish() {
        playerViewModel.cancelOpeningExternalFile()
        super.finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return

        when {
            intent.action == Intent.ACTION_VIEW && intent.data != null -> {
                intent.data?.let { uri ->
                    persistUriPermissionIfNeeded(intent, uri)
                    playerViewModel.playExternalUri(uri)
                }
                clearExternalIntentPayload(intent)
            }

            intent.action == Intent.ACTION_SEND && intent.type?.startsWith("audio/") == true -> {
                resolveStreamUri(intent)?.let { uri ->
                    persistUriPermissionIfNeeded(intent, uri)
                    playerViewModel.playExternalUri(uri)
                }
                clearExternalIntentPayload(intent)
            }
        }
    }

    private fun openFullPlayer() {
        val fullPlayerIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra("ACTION_SHOW_PLAYER", true)
        }
        startActivity(fullPlayerIntent)
        finish()
    }

    private fun resolveStreamUri(intent: Intent): Uri? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_STREAM, Uri::class.java)?.let { return it }
        } else {
            @Suppress("DEPRECATION")
            val legacyUri = intent.getParcelableExtra<Uri>(EXTRA_STREAM)
            if (legacyUri != null) return legacyUri
        }

        intent.clipData?.let { clipData ->
            if (clipData.itemCount > 0) {
                return clipData.getItemAt(0).uri
            }
        }

        return intent.data
    }

    private fun persistUriPermissionIfNeeded(intent: Intent, uri: Uri) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            val hasPersistablePermission = intent.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0
            if (hasPersistablePermission) {
                val takeFlags =
                    (if (intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) {
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    } else {
                        0
                    }) or
                        (if (intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0) {
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        } else {
                            0
                        })
                if (takeFlags != 0) {
                    runCatching { contentResolver.takePersistableUriPermission(uri, takeFlags) }
                }
            }
        }
    }

    private fun clearExternalIntentPayload(intent: Intent) {
        intent.data = null
        intent.clipData = null
        intent.removeExtra(EXTRA_STREAM)
    }
}
