package com.lostf1sh.pixelplayeross.data.haptics

import android.media.audiofx.HapticGenerator
import android.os.Build
import androidx.annotation.RequiresApi
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.service.player.DualPlayerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Rhythm haptics: Android's [HapticGenerator] turns the audio of a session into vibration on
 * devices with haptic-coupled audio output. The generator follows the engine's active audio
 * session, so crossfades and player rebuilds that change the session move it along.
 */
@Singleton
class RhythmHapticsController @Inject constructor(
    private val engine: DualPlayerEngine,
    private val userPreferencesRepository: UserPreferencesRepository,
) {
    private var job: Job? = null
    private var generator: Any? = null
    private var attachedSessionId = 0

    /** Collects on [scope] (main thread) until [detach]. */
    fun attach(scope: CoroutineScope) {
        if (job != null) return
        if (!isSupported()) return
        job = scope.launch {
            combine(
                userPreferencesRepository.rhythmHapticsEnabledFlow,
                engine.activeAudioSessionId,
            ) { enabled, sessionId -> if (enabled) sessionId else 0 }
                .distinctUntilChanged()
                .collect { sessionId -> attachTo(sessionId) }
        }
    }

    fun detach() {
        job?.cancel()
        job = null
        attachTo(0)
    }

    private fun attachTo(sessionId: Int) {
        if (sessionId == attachedSessionId) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) releaseGenerator()
        attachedSessionId = 0
        if (sessionId > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            generator = createGenerator(sessionId)
            if (generator != null) attachedSessionId = sessionId
        }
        engine.setRhythmHapticsActive(attachedSessionId != 0)
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun createGenerator(sessionId: Int): HapticGenerator? = try {
        HapticGenerator.create(sessionId).apply { enabled = true }.also {
            Timber.tag(TAG).d("HapticGenerator attached to session %d", sessionId)
        }
    } catch (e: Exception) {
        // The effect engine can refuse a session (e.g. no haptic-capable output right now).
        Timber.tag(TAG).w(e, "HapticGenerator unavailable for session %d", sessionId)
        null
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun releaseGenerator() {
        (generator as? HapticGenerator)?.let { current ->
            runCatching { current.enabled = false }
            runCatching { current.release() }
        }
        generator = null
    }

    companion object {
        private const val TAG = "RhythmHaptics"

        /** Android 12+ and a device whose audio framework offers the haptic generator effect. */
        fun isSupported(): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && HapticGenerator.isAvailable()
    }
}
