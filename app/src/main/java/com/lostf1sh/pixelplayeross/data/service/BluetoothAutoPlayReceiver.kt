package com.lostf1sh.pixelplayeross.data.service

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
 * no other app can send it.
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
        val majorDeviceClass = if (hasConnectPermission) majorDeviceClassOf(intent) else null

        val pendingResult = goAsync()
        scope.launch {
            try {
                val enabled = EntryPointAccessors
                    .fromApplication(appContext, BluetoothAutoPlayEntryPoint::class.java)
                    .userPreferencesRepository()
                    .bluetoothAutoPlayFlow
                    .first()
                if (AutoPlayPolicy.shouldAutoPlayOnConnection(enabled, hasConnectPermission, majorDeviceClass)) {
                    AutoPlayStarter.start(appContext, AutoPlayTrigger.BLUETOOTH)
                }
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
    private fun majorDeviceClassOf(intent: Intent): Int? = try {
        IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            ?.bluetoothClass
            ?.majorDeviceClass
    } catch (_: SecurityException) {
        null
    }

    private companion object {
        const val TAG = "BluetoothAutoPlay"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
