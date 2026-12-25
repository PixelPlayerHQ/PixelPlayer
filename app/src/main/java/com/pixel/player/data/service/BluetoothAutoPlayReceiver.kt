package com.pixel.player.data.service

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.pixel.player.data.preferences.UserPreferencesRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Starts playback when a Bluetooth audio device (headphones, speaker, car stereo) connects, if
 * Bluetooth auto play is on. [MusicService] waits for the audio route and plays the chosen
 * source ([AutoPlayTrigger.BLUETOOTH]); [AutoPlayStarter] explains how it starts from the
 * background.
 *
 * Exported because Bluetooth (another uid) sends ACL_CONNECTED; it is a protected broadcast, so
 * no other app can send it. Disabled in the manifest while the setting is off ([followSetting]):
 * otherwise every connection would start the app only to find that out.
 */
class BluetoothAutoPlayReceiver : BroadcastReceiver() {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface BluetoothAutoPlayEntryPoint {
        fun userPreferencesRepository(): UserPreferencesRepository
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
        val appContext = context.applicationContext
        val hasConnectPermission = hasBluetoothConnectPermission(appContext)
        val device = IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        val majorDeviceClass = if (hasConnectPermission) device?.let(::majorDeviceClassOf) else null
        val isLowEnergy = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_AUTO) ==
            BluetoothDevice.TRANSPORT_LE

        val pendingResult = goAsync()
        scope.launch {
            try {
                val audioManager = appContext.getSystemService(AudioManager::class.java)
                val target = BluetoothAutoPlayTarget(
                    address = device?.address,
                    outputIdsBefore = audioManager.bluetoothOutputs().mapTo(HashSet()) { it.id },
                    isLowEnergy = isLowEnergy
                )
                val enabled = EntryPointAccessors
                    .fromApplication(appContext, BluetoothAutoPlayEntryPoint::class.java)
                    .userPreferencesRepository()
                    .bluetoothAutoPlayFlow
                    .first()
                if (!AutoPlayPolicy.shouldAutoPlayOnConnection(enabled, hasConnectPermission, majorDeviceClass)) {
                    return@launch
                }
                // The service shows a notification while it waits, so it starts only for audio.
                if (AutoPlayPolicy.mayBeAudio(majorDeviceClass) &&
                    !target.awaitRoute(ROUTE_TIMEOUT_MS, audioManager::bluetoothOutputs)
                ) {
                    Timber.tag(TAG).d("The connected device plays no audio")
                    return@launch
                }
                AutoPlayStarter.start(appContext, AutoPlayTrigger.BLUETOOTH, target.toBundle())
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Bluetooth auto play failed")
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun hasBluetoothConnectPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    // Only called once hasBluetoothConnectPermission() passed.
    @SuppressLint("MissingPermission")
    private fun majorDeviceClassOf(device: BluetoothDevice): Int? = try {
        device.bluetoothClass?.majorDeviceClass
    } catch (_: SecurityException) {
        null
    }

    companion object {
        private const val TAG = "BluetoothAutoPlay"

        /** Android lets the app start a foreground service for ten seconds after the broadcast. */
        private const val ROUTE_TIMEOUT_MS = 8_000L

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /**
         * Turns the receiver on and off with the setting. Collected rather than set by the switch,
         * as a restored backup changes the setting too.
         */
        suspend fun followSetting(context: Context, enabledFlow: Flow<Boolean>) {
            val receiver = ComponentName(context, BluetoothAutoPlayReceiver::class.java)
            enabledFlow.collect { enabled ->
                val state = if (enabled) {
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                } else {
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                }
                val packageManager = context.packageManager
                if (packageManager.getComponentEnabledSetting(receiver) != state) {
                    packageManager.setComponentEnabledSetting(receiver, state, PackageManager.DONT_KILL_APP)
                }
            }
        }
    }
}
