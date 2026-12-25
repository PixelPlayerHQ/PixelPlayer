package com.pixel.player.presentation.viewmodel

import android.content.ComponentCallbacks2
import com.pixel.player.data.preferences.AlbumArtColorAccuracy
import com.pixel.player.data.preferences.AlbumArtPaletteStyle
import com.pixel.player.data.preferences.ThemePreferencesRepository
import com.pixel.player.utils.traceAsyncSection
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.LocalArtworkUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ThemeStateHolder @Inject constructor(
    private val colorSchemeProcessor: ColorSchemeProcessor,
    private val themePreferencesRepository: ThemePreferencesRepository
) {

    @Volatile
    private var scope: CoroutineScope? = null
    private val owners = OwnerStack<CoroutineScope> { it }
    @Volatile
    private var currentPaletteStyle: AlbumArtPaletteStyle = AlbumArtPaletteStyle.default
    @Volatile
    private var currentPaletteAccuracy: Int = AlbumArtColorAccuracy.DEFAULT
    private var paletteRefreshJob: Job? = null

    private val currentArtworkLock = Any()
    /** The current song's cover. Only its colors may be published. */
    private var currentArtworkUri: String? = null

    private val _currentAlbumArtColorSchemePair = MutableStateFlow<ColorSchemePair?>(null)

    /**
     * The colors to show for the current song. While its cover is being processed these are still
     * the previous ones. They are null, which means the system colors, when the song has no cover
     * or its cover cannot be loaded.
     */
    val currentAlbumArtColorSchemePair: StateFlow<ColorSchemePair?> = _currentAlbumArtColorSchemePair.asStateFlow()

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
                themePreferencesRepository.albumArtPaletteStyleFlow,
                themePreferencesRepository.albumArtColorAccuracyFlow
            ) { style, accuracy -> style to accuracy }
                .collectLatest { (style, accuracy) ->
                    val paletteChanged =
                        currentPaletteStyle != style || currentPaletteAccuracy != accuracy
                    currentPaletteStyle = style
                    currentPaletteAccuracy = accuracy

                    if (!paletteChanged) return@collectLatest

                    val uri = synchronized(currentArtworkLock) { currentArtworkUri }
                    if (uri != null) {
                        // Keep what is showing if the artwork cannot be re-read.
                        generateForCurrentPalette(uri)?.let { publish(uri, it) }
                    }
                    refreshCachedAlbumSchemes(except = uri)
                }
        }
    }

    /**
     * Makes [artworkUri] the current song's cover and publishes its colors once they are ready,
     * see [currentAlbumArtColorSchemePair]. Null stands for a song without a cover.
     */
    suspend fun showColorsOf(artworkUri: String?): Unit = traceAsyncSection("ThemeStateHolder.showColorsOf") {
        synchronized(currentArtworkLock) {
            currentArtworkUri = artworkUri
            if (artworkUri == null) _currentAlbumArtColorSchemePair.value = null
        }
        if (artworkUri != null) publishCurrent(artworkUri, generateForCurrentPalette(artworkUri))
    }

    /**
     * Publishes the colors of the current song's cover. Songs can change faster than covers are
     * processed, so the colors of a cover that is no longer current are dropped.
     */
    private fun publishCurrent(artworkUri: String, scheme: ColorSchemePair?) {
        synchronized(currentArtworkLock) {
            if (currentArtworkUri == artworkUri) _currentAlbumArtColorSchemePair.value = scheme
        }
    }

    /** Hands new colors of a cover to everything that shows it. */
    private fun publish(artworkUri: String, scheme: ColorSchemePair?) {
        synchronized(albumColorSchemesLock) {
            individualAlbumColorSchemes[artworkUri]?.mutable
        }?.value = scheme
        publishCurrent(artworkUri, scheme)
    }

    /** The old colors of what is on screen stay until the new ones are ready. */
    private suspend fun refreshObservedLocalArtworkSchemes() {
        val (observed, unobserved) = synchronized(albumColorSchemesLock) {
            individualAlbumColorSchemes.entries
                .filter { LocalArtworkUri.isLocalArtworkUri(it.key) }
                .map { it.key to it.value.mutable }
        }.partition { (_, flow) -> flow.subscriptionCount.value > 0 }
        unobserved.forEach { (_, flow) -> flow.value = null }
        observed.forEach { (uri, flow) -> requestAlbumColorSchemeGeneration(uri, flow) }

        val currentUri = synchronized(currentArtworkLock) { currentArtworkUri }
            ?.takeIf(LocalArtworkUri::isLocalArtworkUri)
            ?: return
        publish(currentUri, generateForCurrentPalette(currentUri))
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
    private suspend fun generateForCurrentPalette(
        uriString: String,
        forceRefresh: Boolean = false
    ): ColorSchemePair? {
        var scheme: ColorSchemePair?
        var attempts = 0
        do {
            val style = currentPaletteStyle
            val accuracy = currentPaletteAccuracy
            scheme = getCurrentArtworkColorScheme(
                albumArtUri = uriString,
                paletteStyle = style,
                colorAccuracyLevel = accuracy,
                forceRefresh = forceRefresh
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
    /** A page of album cards must not take every core. The current song's cover does not wait here. */
    private val albumGenerationPermits = Semaphore(2)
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

        var scheme: ColorSchemePair? = null
        val requestedArtworkVersion = AlbumArtUtils.artworkCacheVersion.value
        requestScope.launch(Dispatchers.IO) {
            scheme = generateAlbumColorScheme(uriString)
        }.invokeOnCompletion { failure ->
            // Runs even when the scope was already cancelled and the job never started, so the
            // cover never stays marked as pending.
            val targets = synchronized(pendingAlbumColorSchemeLock) {
                if (failure != null) cancelledAlbumSchemeUris.add(uriString)
                pendingAlbumColorSchemeTargets.remove(uriString)?.toList().orEmpty()
            }
            if (failure != null) {
                // A cancelled job can end after the next scope looked for covers to retry.
                if (scope !== requestScope) {
                    targets.forEach { requestAlbumColorSchemeGeneration(uriString, it) }
                }
                return@invokeOnCompletion
            }
            if (LocalArtworkUri.isLocalArtworkUri(uriString) &&
                requestedArtworkVersion != AlbumArtUtils.artworkCacheVersion.value
            ) {
                targets.forEach { requestAlbumColorSchemeGeneration(uriString, it) }
            } else {
                targets.forEach { it.value = scheme }
            }
        }
    }

    private suspend fun generateAlbumColorScheme(uriString: String): ColorSchemePair? =
        albumGenerationPermits.withPermit { generateForCurrentPalette(uriString) }

    private fun albumColorSchemeEntry(uriString: String): CachedAlbumColorScheme =
        synchronized(albumColorSchemesLock) {
            individualAlbumColorSchemes.getOrPut(uriString) { CachedAlbumColorScheme() }
        }

    fun getAlbumColorSchemeFlow(
        uriString: String,
        eager: Boolean = true
    ): StateFlow<ColorSchemePair?> {
        if (uriString.isBlank()) return emptyAlbumColorScheme

        val entry = albumColorSchemeEntry(uriString)
        if (eager && entry.mutable.value == null) {
            requestAlbumColorSchemeGeneration(uriString, entry.mutable)
        }
        return entry.readOnly
    }

    fun ensureAlbumColorScheme(uriString: String) {
        if (uriString.isBlank()) return

        val targetFlow = albumColorSchemeEntry(uriString).mutable
        if (targetFlow.value != null) return
        requestAlbumColorSchemeGeneration(uriString, targetFlow)
    }

    /**
     * Fills the flow of [getAlbumColorSchemeFlow] like [ensureAlbumColorScheme], but is cancelled
     * with its caller, e.g. a card that is scrolled off the screen.
     */
    suspend fun loadAlbumColorScheme(uriString: String) {
        if (uriString.isBlank()) return

        val targetFlow = albumColorSchemeEntry(uriString).mutable
        if (targetFlow.value == null) targetFlow.value = generateAlbumColorScheme(uriString)
    }

    /** The colors of a cover if they were made before, or null. Never loads the cover. */
    suspend fun getCachedColorScheme(uriString: String): ColorSchemePair? =
        colorSchemeProcessor.getCachedColorScheme(uriString, currentPaletteStyle, currentPaletteAccuracy)

    /** The colors of a cover. They are cached, so asking early makes them ready for later. */
    suspend fun getOrGenerateColorScheme(uriString: String): ColorSchemePair? =
        generateForCurrentPalette(uriString)

    /**
     * Makes the colors of a cover again and updates everything that shows them. Returns null and
     * keeps the old colors when the cover cannot be read.
     */
    suspend fun regenerateColorScheme(uriString: String): ColorSchemePair? =
        generateForCurrentPalette(uriString, forceRefresh = true)?.also { publish(uriString, it) }

    /**
     * Reads the cover again after its image changed and updates everything that shows its colors.
     * The old colors belong to the old image, so they go even when the new one cannot be read.
     */
    suspend fun forceRegenerateColorScheme(uriString: String): ColorSchemePair? {
        colorSchemeProcessor.invalidateScheme(uriString)
        return generateForCurrentPalette(uriString, forceRefresh = true).also { publish(uriString, it) }
    }

    @Suppress("DEPRECATION")
    fun trimMemory(level: Int) {
        val isRunningLowOrCritical =
            level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW until ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        val isBackgroundPressure = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND

        colorSchemeProcessor.clearMemoryCache()

        if (isRunningLowOrCritical || isBackgroundPressure) {
            synchronized(albumColorSchemesLock) {
                individualAlbumColorSchemes.entries.removeIf { (_, entry) ->
                    entry.mutable.subscriptionCount.value == 0
                }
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
