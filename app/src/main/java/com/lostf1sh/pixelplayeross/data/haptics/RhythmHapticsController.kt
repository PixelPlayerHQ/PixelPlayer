package com.lostf1sh.pixelplayeross.data.haptics

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.HapticGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.service.player.DualPlayerEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Rhythm haptics: Android's [HapticGenerator] turns the audio of a session into vibration on
 * devices with haptic-coupled audio output. The generator follows the engine's active audio
 * session, disables audio offload *before* creating the effect so offload does not reject it,
 * and retries when the audio output route changes (e.g., Bluetooth disconnecting back to speaker).
 */
@Singleton
class RhythmHapticsController internal constructor(
    private val engine: DualPlayerEngine,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val audioManager: AudioManager?,
    private val supportedCheck: () -> Boolean,
    private val generatorFactory: (Int) -> AutoCloseable?,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        engine: DualPlayerEngine,
        userPreferencesRepository: UserPreferencesRepository,
    ) : this(
        engine = engine,
        userPreferencesRepository = userPreferencesRepository,
        audioManager = context.getSystemService(AudioManager::class.java),
        supportedCheck = ::isSupported,
        generatorFactory = { sessionId ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                createPlatformGenerator(sessionId)
            } else {
                null
            }
        },
    )

    private var job: Job? = null
    private var generator: AutoCloseable? = null
    private var attachedSessionId = 0
    private val routeGeneration = MutableStateFlow(0)
    private var audioDeviceCallback: AudioDeviceCallback? = null

    /** Collects on [scope] (main thread) until [detach]. */
    fun attach(scope: CoroutineScope) {
        if (job != null) return
        if (!supportedCheck()) return
        registerRouteCallback()
        job = scope.launch {
            combine(
                userPreferencesRepository.rhythmHapticsEnabledFlow,
                engine.activeAudioSessionId,
                routeGeneration,
            ) { enabled, sessionId, routeTick ->
                Triple(enabled, sessionId, routeTick)
            }
                .distinctUntilChanged()
                .collect { (enabled, sessionId, _) ->
                    reconcile(enabled, sessionId)
                }
        }
    }

    fun detach() {
        job?.cancel()
        job = null
        unregisterRouteCallback()
        releaseGenerator()
        attachedSessionId = 0
        engine.setRhythmHapticsActive(false)
    }

    internal fun onAudioRouteChanged() {
        routeGeneration.value = routeGeneration.value + 1
    }

    private fun reconcile(enabled: Boolean, sessionId: Int) {
        if (!enabled || sessionId <= 0) {
            releaseGenerator()
            attachedSessionId = 0
            engine.setRhythmHapticsActive(false)
            return
        }
        // Disable offload BEFORE attaching HapticGenerator so the audio framework sees a PCM session.
        engine.setRhythmHapticsActive(true)
        if (sessionId == attachedSessionId && generator != null) return
        releaseGenerator()
        attachedSessionId = 0
        val created = generatorFactory(sessionId)
        if (created != null) {
            generator = created
            attachedSessionId = sessionId
        }
    }

    private fun releaseGenerator() {
        generator?.let { current ->
            runCatching { current.close() }
        }
        generator = null
    }

    private fun registerRouteCallback() {
        val manager = audioManager ?: return
        if (audioDeviceCallback != null) return
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                onAudioRouteChanged()
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                onAudioRouteChanged()
            }
        }
        audioDeviceCallback = callback
        runCatching { manager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper())) }
            .onFailure { Timber.tag(TAG).w(it, "Could not register audio route callback for haptics") }
    }

    private fun unregisterRouteCallback() {
        val callback = audioDeviceCallback ?: return
        audioDeviceCallback = null
        runCatching { audioManager?.unregisterAudioDeviceCallback(callback) }
    }

    companion object {
        private const val TAG = "RhythmHaptics"

        /** Android 12+ and a device whose audio framework offers the haptic generator effect. */
        fun isSupported(): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && HapticGenerator.isAvailable()

        @RequiresApi(Build.VERSION_CODES.S)
        private fun createPlatformGenerator(sessionId: Int): AutoCloseable? = try {
            val instance = HapticGenerator.create(sessionId).apply { enabled = true }
            Timber.tag(TAG).d("HapticGenerator attached to session %d", sessionId)
            AutoCloseable {
                runCatching { instance.enabled = false }
                runCatching { instance.release() }
            }
        } catch (e: Exception) {
            // The effect engine can refuse a session (e.g. no haptic-capable output right now).
            Timber.tag(TAG).w(e, "HapticGenerator unavailable for session %d", sessionId)
            null
        }
    }
}
