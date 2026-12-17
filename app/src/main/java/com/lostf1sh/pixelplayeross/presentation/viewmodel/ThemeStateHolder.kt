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
                .collect { (style, accuracy) ->
                    val paletteChanged =
                        currentPaletteStyle != style || currentPaletteAccuracy != accuracy
                    currentPaletteStyle = style
                    currentPaletteAccuracy = accuracy

                    if (!paletteChanged) return@collect

                    val uri = _currentAlbumArtUri.value ?: return@collect
                    val refreshedScheme = getCurrentArtworkColorScheme(
                        albumArtUri = uri,
                        paletteStyle = style,
                        colorAccuracyLevel = accuracy
                    )
                    _currentAlbumArtColorSchemePair.value = refreshedScheme
                    synchronized(albumColorSchemesLock) {
                        individualAlbumColorSchemes[uri]?.mutable
                    }?.value = refreshedScheme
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
        try {
            if (albumArtUriAsUri == null) {
                if (!isPreload && currentSongUriString == null) {
                    _currentAlbumArtColorSchemePair.value = null
                    _currentAlbumArtUri.value = null
                }
                return@traceAsyncSection
            }

            val uriString = albumArtUriAsUri.toString()
            val schemePair = getCurrentArtworkColorScheme(
                albumArtUri = uriString,
                paletteStyle = currentPaletteStyle,
                colorAccuracyLevel = currentPaletteAccuracy
            )

            if (!isPreload && currentSongUriString == uriString) {
                _currentAlbumArtColorSchemePair.value = schemePair
                _currentAlbumArtUri.value = uriString
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isPreload && albumArtUriAsUri != null && currentSongUriString == albumArtUriAsUri.toString()) {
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
        val scheme = getCurrentArtworkColorScheme(
            albumArtUri = currentUri,
            paletteStyle = currentPaletteStyle,
            colorAccuracyLevel = currentPaletteAccuracy
        )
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

    private fun requestAlbumColorSchemeGeneration(
        uriString: String,
        targetFlow: MutableStateFlow<ColorSchemePair?>
    ) {
        if (uriString.isBlank()) return

        val shouldStartRequest = synchronized(pendingAlbumColorSchemeLock) {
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
            }
            return
        }

        requestScope.launch(Dispatchers.IO) {
            var scheme: ColorSchemePair? = null
            var cancelled = false
            val requestedArtworkVersion = AlbumArtUtils.artworkCacheVersion.value
            try {
                scheme = getCurrentArtworkColorScheme(
                    albumArtUri = uriString,
                    paletteStyle = currentPaletteStyle,
                    colorAccuracyLevel = currentPaletteAccuracy
                )
            } catch (e: CancellationException) {
                cancelled = true
                throw e
            } catch (_: Exception) {
            } finally {
                val targets = synchronized(pendingAlbumColorSchemeLock) {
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
         return getCurrentArtworkColorScheme(
             albumArtUri = uriString,
             paletteStyle = currentPaletteStyle,
             colorAccuracyLevel = currentPaletteAccuracy
         )
    }

    suspend fun forceRegenerateColorScheme(
        uriString: String?,
        regenerateAllStyles: Boolean = false
    ) {
         if (uriString == null) {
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
        val isRunningCritical =
            level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL until ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        val isBackgroundPressure = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND

        colorSchemeProcessor.clearMemoryCache()
        clearExtractedColorCache()

        if (isRunningCritical || isBackgroundPressure) {
            synchronized(albumColorSchemesLock) {
                individualAlbumColorSchemes.entries.removeIf { (_, entry) ->
                    entry.mutable.subscriptionCount.value == 0
                }
            }
        }

        if (isRunningCritical || level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE) {
            synchronized(pendingAlbumColorSchemeLock) {
                pendingAlbumColorSchemeTargets.clear()
            }
        }
    }

    fun onCleared(owner: CoroutineScope) {
        // A stale PlayerViewModel clearing leaves the newer binding alone; the current one
        // clearing hands extraction back to the previous live PlayerViewModel, whose own
        // collectors above are still running. Going scope-less instead would stop album color
        // extraction until process restart.
        owners.remove(owner) { next -> scope = next }
    }

}
