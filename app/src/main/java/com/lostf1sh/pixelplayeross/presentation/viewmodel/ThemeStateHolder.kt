package com.lostf1sh.pixelplayeross.presentation.viewmodel

import android.net.Uri
import android.content.ComponentCallbacks2
import androidx.compose.ui.graphics.Color
import com.lostf1sh.pixelplayeross.data.preferences.AlbumArtColorAccuracy
import com.lostf1sh.pixelplayeross.data.preferences.AlbumArtPaletteStyle
import com.lostf1sh.pixelplayeross.data.preferences.ThemePreferencesRepository
import com.lostf1sh.pixelplayeross.ui.theme.DarkColorScheme
import com.lostf1sh.pixelplayeross.ui.theme.clearExtractedColorCache
import com.lostf1sh.pixelplayeross.utils.traceAsyncSection
import com.lostf1sh.pixelplayeross.utils.AlbumArtUtils
import com.lostf1sh.pixelplayeross.utils.LocalArtworkUri
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ThemeStateHolder @Inject constructor(
    private val colorSchemeProcessor: ColorSchemeProcessor,
    private val themePreferencesRepository: ThemePreferencesRepository
) {

    private var scope: CoroutineScope? = null
    private val owners = OwnerStack<CoroutineScope> { it }
    @Volatile
    private var currentPaletteStyle: AlbumArtPaletteStyle = AlbumArtPaletteStyle.default
    @Volatile
    private var currentPaletteAccuracy: Int = AlbumArtColorAccuracy.DEFAULT
    private var paletteRefreshJob: Job? = null
    /** Bumped by every current-song request; only the newest one may publish its result. */
    private val currentArtworkRequest = AtomicLong()

    private val _currentAlbumArtColorSchemePair = MutableStateFlow<ColorSchemePair?>(null)
    val currentAlbumArtColorSchemePair: StateFlow<ColorSchemePair?> = _currentAlbumArtColorSchemePair.asStateFlow()
    private val _currentAlbumArtUri = MutableStateFlow<String?>(null)
    val currentAlbumArtUri: StateFlow<String?> = _currentAlbumArtUri.asStateFlow()

    private val _lavaLampColors = MutableStateFlow<ImmutableList<Color>>(persistentListOf())
    val lavaLampColors: StateFlow<ImmutableList<Color>> = _lavaLampColors.asStateFlow()

    private val playerThemePreference = themePreferencesRepository.playerThemePreferenceFlow

    private val _activePlayerColorSchemePair = MutableStateFlow<ColorSchemePair?>(null)
    val activePlayerColorSchemePair: StateFlow<ColorSchemePair?> = _activePlayerColorSchemePair.asStateFlow()

    fun initialize(scope: CoroutineScope) {
        owners.push(scope)
        this.scope = scope
        requestEmptyAlbumSchemes()
        var observedArtworkVersion = AlbumArtUtils.artworkCacheVersion.value

        scope.launch {
            AlbumArtUtils.artworkCacheVersion.collectLatest { version ->
                if (version == observedArtworkVersion) return@collectLatest
                observedArtworkVersion = version
                refreshObservedLocalArtworkSchemes()
            }
        }

        scope.launch {
            combine(
                playerThemePreference,
                themePreferencesRepository.globalNowPlayingThemeEnabledFlow,
                _currentAlbumArtColorSchemePair
            ) { playerPref, useNowPlayingColorsAppWide, albumScheme ->
                if (
                    playerPref == com.lostf1sh.pixelplayeross.data.preferences.ThemePreference.ALBUM_ART ||
                    useNowPlayingColorsAppWide
                ) {
                    albumScheme
                } else {
                    null
                }
            }.collect { _activePlayerColorSchemePair.value = it }
        }

        scope.launch {
            combine(
                themePreferencesRepository.albumArtPaletteStyleFlow,
                themePreferencesRepository.albumArtColorAccuracyFlow
            ) { style, accuracy -> style to accuracy }
                .collectLatest { (style, accuracy) ->
                    val paletteChanged =
                        currentPaletteStyle != style || currentPaletteAccuracy != accuracy
                    currentPaletteStyle = style
                    currentPaletteAccuracy = accuracy

                    if (!paletteChanged) return@collectLatest

                    val uri = _currentAlbumArtUri.value
                    if (uri != null) {
                        val request = currentArtworkRequest.get()
                        // Keep what is showing if the artwork cannot be re-read, and never hand
                        // a finished scheme over a newer song's request.
                        val refreshedScheme = generateForCurrentPalette(uri)
                        if (refreshedScheme != null) {
                            synchronized(albumColorSchemesLock) {
                                individualAlbumColorSchemes[uri]?.mutable
                            }?.value = refreshedScheme
                            if (currentArtworkRequest.get() == request && _currentAlbumArtUri.value == uri) {
                                _currentAlbumArtColorSchemePair.value = refreshedScheme
                            }
                        }
                    }
                    refreshCachedAlbumSchemes(except = uri)
                }
        }

        scope.launch {
            activePlayerColorSchemePair.collect { schemePair ->
                 updateLavaLampColors(schemePair)
            }
        }
    }

    suspend fun extractAndGenerateColorScheme(
        albumArtUriAsUri: Uri?,
        currentSongUriString: String?,
        isPreload: Boolean = false
    ): Unit = traceAsyncSection("ThemeStateHolder.extractAndGenerateColorScheme") {
        val uriString = albumArtUriAsUri?.toString()
        // Songs can change faster than artwork is processed: an older song's result, failure or
        // cancellation finishing late must not overwrite the palette of the song now playing.
        val requestId = if (!isPreload && currentSongUriString == uriString) {
            currentArtworkRequest.incrementAndGet()
        } else {
            null
        }
        fun isNewestRequest() = requestId != null && currentArtworkRequest.get() == requestId
        try {
            if (uriString == null) {
                if (isNewestRequest()) {
                    _currentAlbumArtColorSchemePair.value = null
                    _currentAlbumArtUri.value = null
                }
                return@traceAsyncSection
            }

            val schemePair = generateForCurrentPalette(uriString)

            if (isNewestRequest()) {
                _currentAlbumArtColorSchemePair.value = schemePair
                _currentAlbumArtUri.value = uriString
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isNewestRequest()) {
                _currentAlbumArtColorSchemePair.value = null
                _currentAlbumArtUri.value = null
            }
        }
    }

    private fun updateLavaLampColors(schemePair: ColorSchemePair?) {
        val schemeForLava = schemePair?.dark ?: DarkColorScheme
        _lavaLampColors.update {
            listOf(schemeForLava.primary, schemeForLava.secondary, schemeForLava.tertiary).distinct().toImmutableList()
        }
    }

    private suspend fun refreshObservedLocalArtworkSchemes() {
        val localFlows = synchronized(albumColorSchemesLock) {
            individualAlbumColorSchemes.entries
                .filter { LocalArtworkUri.isLocalArtworkUri(it.key) }
                .map { it.key to it.value.mutable }
        }
        localFlows.forEach { (_, flow) -> flow.value = null }
        localFlows.filter { (_, flow) -> flow.subscriptionCount.value > 0 }
            .forEach { (uri, flow) -> requestAlbumColorSchemeGeneration(uri, flow) }

        val currentUri = _currentAlbumArtUri.value?.takeIf(LocalArtworkUri::isLocalArtworkUri) ?: return
        _currentAlbumArtColorSchemePair.value = null
        val scheme = generateForCurrentPalette(currentUri)
        if (_currentAlbumArtUri.value == currentUri) {
            _currentAlbumArtColorSchemePair.value = scheme
            synchronized(albumColorSchemesLock) {
                individualAlbumColorSchemes[currentUri]?.mutable
            }?.value = scheme
        }
    }

    private suspend fun getCurrentArtworkColorScheme(
        albumArtUri: String,
        paletteStyle: AlbumArtPaletteStyle,
        colorAccuracyLevel: Int,
        forceRefresh: Boolean = false
    ): ColorSchemePair? {
        while (true) {
            currentCoroutineContext().ensureActive()
            val artworkVersion = AlbumArtUtils.artworkCacheVersion.value
            val scheme = colorSchemeProcessor.getOrGenerateColorScheme(
                albumArtUri = albumArtUri,
                paletteStyle = paletteStyle,
                colorAccuracyLevel = colorAccuracyLevel,
                forceRefresh = forceRefresh
            )
            if (!LocalArtworkUri.isLocalArtworkUri(albumArtUri) ||
                artworkVersion == AlbumArtUtils.artworkCacheVersion.value
            ) {
                return scheme
            }
        }
    }

    /**
     * Generates with the style and accuracy that are current, and goes again if they changed
     * while it ran. The preferences load asynchronously, so the first artwork of a launch can
     * otherwise finish with the default style and stay on screen until the next song.
     */
    private suspend fun generateForCurrentPalette(uriString: String): ColorSchemePair? {
        var scheme: ColorSchemePair?
        var attempts = 0
        do {
            val style = currentPaletteStyle
            val accuracy = currentPaletteAccuracy
            scheme = getCurrentArtworkColorScheme(
                albumArtUri = uriString,
                paletteStyle = style,
                colorAccuracyLevel = accuracy
            )
            val settled = style == currentPaletteStyle && accuracy == currentPaletteAccuracy
        } while (!settled && ++attempts < MAX_PALETTE_RETRIES)
        return scheme
    }

    /**
     * Brings the per-album schemes (cards, lists, genre screens) to the new style. They are held
     * until evicted and only ever generated while empty, so without this they would keep the old
     * palette. The current song is handled by the caller; the rest keep their old scheme until
     * the new one is ready, on-screen ones first and one at a time so a big cache does not
     * stampede.
     */
    private fun refreshCachedAlbumSchemes(except: String?) {
        paletteRefreshJob?.cancel()
        // Snapshot under the lock: the map is access-ordered, so even reads mutate it.
        val stale = synchronized(albumColorSchemesLock) {
            individualAlbumColorSchemes.entries
                .filter { (uri, entry) -> uri != except && entry.mutable.value != null }
                .map { (uri, entry) -> uri to entry.mutable }
        }.sortedByDescending { (_, flow) -> flow.subscriptionCount.value > 0 }
        if (stale.isEmpty()) return

        paletteRefreshJob = scope?.launch(Dispatchers.IO) {
            for ((uri, flow) in stale) {
                flow.value = generateForCurrentPalette(uri) ?: continue
            }
        }
    }

    /**
     * A scope that went away (theme or ViewModel recreation) cancels its in-flight generations,
     * leaving their flows empty with nothing to retry them; consumers still holding those flows
     * would keep the fallback colour instead of the artwork colour. Only retries generations that
     * were cancelled or still have active collectors, avoiding a stampede over lazy or permanently
     * failed entries.
     */
    private fun requestEmptyAlbumSchemes() {
        val cancelledUris = synchronized(pendingAlbumColorSchemeLock) {
            cancelledAlbumSchemeUris.toSet().also { cancelledAlbumSchemeUris.clear() }
        }
        val toRetry = synchronized(albumColorSchemesLock) {
            individualAlbumColorSchemes.entries
                .filter { (uri, entry) ->
                    entry.mutable.value == null &&
                        (uri in cancelledUris || entry.mutable.subscriptionCount.value > 0)
                }
                .map { (uri, entry) -> uri to entry.mutable }
        }
        toRetry.forEach { (uri, flow) -> requestAlbumColorSchemeGeneration(uri, flow) }
    }

    private class CachedAlbumColorScheme(
        val mutable: MutableStateFlow<ColorSchemePair?> = MutableStateFlow(null),
        val readOnly: StateFlow<ColorSchemePair?> = mutable.asStateFlow()
    )

    private val albumColorSchemesLock = Any()
    private val individualAlbumColorSchemes = object : LinkedHashMap<String, CachedAlbumColorScheme>(
        32, 0.75f, true
    ) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedAlbumColorScheme>?): Boolean {
            return size > 96
        }
    }

    private val emptyAlbumColorScheme = MutableStateFlow<ColorSchemePair?>(null).asStateFlow()
    private val pendingAlbumColorSchemeLock = Any()
    private val pendingAlbumColorSchemeTargets = mutableMapOf<String, MutableSet<MutableStateFlow<ColorSchemePair?>>>()
    private val cancelledAlbumSchemeUris = mutableSetOf<String>()

    private fun requestAlbumColorSchemeGeneration(
        uriString: String,
        targetFlow: MutableStateFlow<ColorSchemePair?>
    ) {
        if (uriString.isBlank()) return

        val shouldStartRequest = synchronized(pendingAlbumColorSchemeLock) {
            cancelledAlbumSchemeUris.remove(uriString)
            val existingTargets = pendingAlbumColorSchemeTargets[uriString]
            if (existingTargets != null) {
                existingTargets.add(targetFlow)
                false
            } else {
                pendingAlbumColorSchemeTargets[uriString] = mutableSetOf(targetFlow)
                true
            }
        }

        if (!shouldStartRequest) return

        val requestScope = scope
        if (requestScope == null) {
            synchronized(pendingAlbumColorSchemeLock) {
                pendingAlbumColorSchemeTargets.remove(uriString)
                cancelledAlbumSchemeUris.add(uriString)
            }
            return
        }

        requestScope.launch(Dispatchers.IO) {
            var scheme: ColorSchemePair? = null
            var cancelled = false
            val requestedArtworkVersion = AlbumArtUtils.artworkCacheVersion.value
            try {
                scheme = generateForCurrentPalette(uriString)
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            } catch (_: Exception) {
            } finally {
                val targets = synchronized(pendingAlbumColorSchemeLock) {
                    if (cancelled) cancelledAlbumSchemeUris.add(uriString)
                    pendingAlbumColorSchemeTargets.remove(uriString)?.toList().orEmpty()
                }
                if (!cancelled) {
                    if (LocalArtworkUri.isLocalArtworkUri(uriString) &&
                        requestedArtworkVersion != AlbumArtUtils.artworkCacheVersion.value
                    ) {
                        targets.forEach { requestAlbumColorSchemeGeneration(uriString, it) }
                    } else {
                        targets.forEach { it.value = scheme }
                    }
                }
            }
        }
    }

    fun getAlbumColorSchemeFlow(
        uriString: String,
        eager: Boolean = true
    ): StateFlow<ColorSchemePair?> {
        if (uriString.isBlank()) return emptyAlbumColorScheme

        val entry = synchronized(albumColorSchemesLock) {
            individualAlbumColorSchemes[uriString] ?: CachedAlbumColorScheme().also {
                individualAlbumColorSchemes[uriString] = it
            }
        }
        if (eager && entry.mutable.value == null) {
            requestAlbumColorSchemeGeneration(uriString, entry.mutable)
        }
        return entry.readOnly
    }

    fun ensureAlbumColorScheme(uriString: String) {
        if (uriString.isBlank()) return

        val targetFlow = synchronized(albumColorSchemesLock) {
            (individualAlbumColorSchemes[uriString] ?: CachedAlbumColorScheme().also {
                individualAlbumColorSchemes[uriString] = it
            }).mutable
        }

        if (targetFlow.value != null) return
        requestAlbumColorSchemeGeneration(uriString, targetFlow)
    }
    
    suspend fun getOrGenerateColorScheme(uriString: String): ColorSchemePair? {
         return generateForCurrentPalette(uriString)
    }

    suspend fun forceRegenerateColorScheme(
        uriString: String?,
        regenerateAllStyles: Boolean = false
    ) {
         if (uriString == null) {
             currentArtworkRequest.incrementAndGet()
             _currentAlbumArtColorSchemePair.value = null
             _currentAlbumArtUri.value = null
             return
         }

         Timber.tag("ThemeStateHolder").d("forceRegenerateColorScheme called for: $uriString")
         Timber.tag("ThemeStateHolder").d("Current tracked global URI: ${_currentAlbumArtUri.value}")
         
         colorSchemeProcessor.invalidateScheme(uriString)

         val newScheme = if (regenerateAllStyles) {
             var selectedStyleScheme: ColorSchemePair? = null
             AlbumArtPaletteStyle.entries.forEach { style ->
                 val generated = getCurrentArtworkColorScheme(
                     albumArtUri = uriString,
                     paletteStyle = style,
                     colorAccuracyLevel = currentPaletteAccuracy,
                     forceRefresh = true
                 )
                 if (style == currentPaletteStyle) {
                     selectedStyleScheme = generated
                 }
             }
             selectedStyleScheme
         } else {
             getCurrentArtworkColorScheme(
                 albumArtUri = uriString,
                 paletteStyle = currentPaletteStyle,
                 colorAccuracyLevel = currentPaletteAccuracy,
                 forceRefresh = true
             )
         }

         val activeFlow = synchronized(albumColorSchemesLock) {
             individualAlbumColorSchemes[uriString]?.mutable
         }
         if (activeFlow != null) {
             activeFlow.value = newScheme
         }
         
         if (_currentAlbumArtUri.value == uriString) {
             Timber.tag("ThemeStateHolder").d("Updating global color scheme flow directly.")
             _currentAlbumArtColorSchemePair.value = newScheme
         } else {
             Timber.tag("ThemeStateHolder").d("Global URI did not match. Skipping global update.")
         }
    }

    @Suppress("DEPRECATION")
    fun trimMemory(level: Int) {
        val isRunningLowOrCritical =
            level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW until ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        val isRunningCritical =
            level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL until ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        val isBackgroundPressure = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND

        colorSchemeProcessor.clearMemoryCache()
        clearExtractedColorCache()

        if (isRunningLowOrCritical || isBackgroundPressure) {
            synchronized(albumColorSchemesLock) {
                individualAlbumColorSchemes.entries.removeIf { (_, entry) ->
                    entry.mutable.subscriptionCount.value == 0
                }
            }
        }

        if (isRunningCritical || level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE) {
            synchronized(pendingAlbumColorSchemeLock) {
                pendingAlbumColorSchemeTargets.clear()
                cancelledAlbumSchemeUris.clear()
            }
        }
    }

    fun onCleared(owner: CoroutineScope) {
        // A stale PlayerViewModel clearing leaves the newer binding alone; the current one
        // clearing hands extraction back to the previous live PlayerViewModel, whose own
        // collectors above are still running. Going scope-less instead would stop album color
        // extraction until process restart.
        owners.remove(owner) { next ->
            scope = next
            if (next != null) requestEmptyAlbumSchemes()
        }
    }

    private companion object {
        /** Passes a generation may spend chasing a palette setting that keeps changing. */
        const val MAX_PALETTE_RETRIES = 3
    }
}
