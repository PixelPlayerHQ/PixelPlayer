package com.pixel.player.data.haptics

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.media.audiofx.HapticGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.service.player.DualPlayerEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Rhythm haptics: Android's [HapticGenerator] turns the audio of a session into vibration on
 * devices with haptic-coupled audio output. The generator follows the engine's active audio
 * session, disables audio offload *before* creating the effect so offload does not reject it,
 * and retries when the audio output route changes (e.g., Bluetooth disconnecting back to speaker).
 * While there is no effect, playback goes on as if the setting were off.
 *
 * Nothing asks the audio server anything while the setting is off, and whether the device can do
 * it is asked once, off the main thread.
 */
@Singleton
class RhythmHapticsController internal constructor(
    private val engine: DualPlayerEngine,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val audioManager: AudioManager?,
    private val supportedCheck: () -> Boolean,
    private val generatorFactory: (Int) -> AutoCloseable?,
    private val supportCheckDispatcher: CoroutineDispatcher,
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
        supportCheckDispatcher = Dispatchers.Default,
    )

    private var job: Job? = null
    private var generator: AutoCloseable? = null
    private var attachedSessionId = 0
    private val routeGeneration = MutableStateFlow(0)
    private var audioDeviceCallback: AudioDeviceCallback? = null

    /** Collects on [scope] (main thread) until [detach]. */
    fun attach(scope: CoroutineScope) {
        if (job != null) return
        job = scope.launch {
            userPreferencesRepository.rhythmHapticsEnabledFlow.collectLatest { enabled ->
                if (!enabled || !withContext(supportCheckDispatcher) { supportedCheck() }) {
                    turnOff()
                    return@collectLatest
                }
                registerRouteCallback()
                combine(engine.activeAudioSessionId, routeGeneration, ::Pair)
                    .collectLatest { (sessionId, _) -> follow(sessionId) }
            }
        }
    }

    fun detach() {
        job?.cancel()
        job = null
        turnOff()
    }

    private fun turnOff() {
        unregisterRouteCallback()
        playWithoutEffect()
    }

    internal fun onAudioRouteChanged() {
        routeGeneration.value = routeGeneration.value + 1
    }

    private suspend fun follow(sessionId: Int) {
        if (sessionId <= 0) {
            playWithoutEffect()
            return
        }
        // Disable offload BEFORE attaching HapticGenerator so the audio framework sees a PCM session.
        engine.setRhythmHapticsActive(true)
        if (sessionId == attachedSessionId && generator != null) return
        releaseGenerator()
        // A song that was offloaded until now refuses the effect until its audio was rebuilt.
        val created = generatorFactory(sessionId) ?: run {
            delay(OFFLOAD_EXIT_MS)
            generatorFactory(sessionId)
        }
        if (created == null) {
            playWithoutEffect()
            return
        }
        generator = created
        attachedSessionId = sessionId
        engine.setHapticChannelsMuted(false)
    }

    private fun playWithoutEffect() {
        releaseGenerator()
        engine.setHapticChannelsMuted(true)
        engine.setRhythmHapticsActive(false)
    }

    private fun releaseGenerator() {
        generator?.let { current ->
            runCatching { current.close() }
        }
        generator = null
        attachedSessionId = 0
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
        private const val OFFLOAD_EXIT_MS = 1_000L

        private val supported by lazy {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && HapticGenerator.isAvailable()
        }

        /**
         * Android 12+ and a device whose audio framework offers the haptic generator effect. The
         * first call takes some twenty Binder calls to the audio server.
         */
        fun isSupported(): Boolean = supported

        @RequiresApi(Build.VERSION_CODES.S)
        private fun createPlatformGenerator(sessionId: Int): AutoCloseable? = try {
            val instance = HapticGenerator.create(sessionId)
            val status = instance.setEnabled(true)
            if (status == AudioEffect.SUCCESS) {
                Timber.tag(TAG).d("HapticGenerator attached to session %d", sessionId)
                AutoCloseable {
                    runCatching { instance.setEnabled(false) }
                    runCatching { instance.release() }
                }
            } else {
                Timber.tag(TAG).w("HapticGenerator refused session %d (%d)", sessionId, status)
                instance.release()
                null
            }
        } catch (e: Exception) {
            // The effect engine can refuse a session (e.g. no haptic-capable output right now).
            Timber.tag(TAG).w(e, "HapticGenerator unavailable for session %d", sessionId)
            null
        }
    }
}
