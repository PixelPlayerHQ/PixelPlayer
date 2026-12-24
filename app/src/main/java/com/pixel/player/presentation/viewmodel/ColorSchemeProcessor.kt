package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Size
import com.pixel.player.data.preferences.AlbumArtColorAccuracy
import com.pixel.player.data.preferences.AlbumArtPaletteStyle
import com.pixel.player.data.database.AlbumArtThemeDao
import com.pixel.player.data.database.AlbumArtThemeEntity
import com.pixel.player.data.database.StoredColorSchemeValues
import com.pixel.player.data.database.toComposeColor
import com.pixel.player.data.provider.SharedArtworkContentProvider
import com.pixel.player.utils.LocalArtworkUri
import com.pixel.player.utils.SharedWork
import com.pixel.player.utils.traceAsyncSection
import com.pixel.player.ui.theme.ColorExtractionConfig
import com.pixel.player.ui.theme.extractSeedColor
import com.pixel.player.ui.theme.generateColorSchemeFromSeed
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Makes the color schemes of covers and keeps them in memory and in the database.
 *
 * A scheme belongs to the cover's in-app URI, whichever form of it the caller has. Requests for
 * the same scheme share one computation.
 */
@Singleton
class ColorSchemeProcessor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val albumArtThemeDao: AlbumArtThemeDao
) {
    private data class SchemeKey(val artworkUri: String, val style: String)

    private data class SchemeRequest(
        val key: SchemeKey,
        val persist: Boolean,
        val forceRefresh: Boolean
    )

    private val memoryCache = LruCache<SchemeKey, ColorSchemePair>(20)
    private val sharedWork = SharedWork<SchemeRequest, ColorSchemePair?>(
        CoroutineScope(SupervisorJob() + Dispatchers.Default)
    )

    /** Keeps a scheme made from a cover that was replaced meanwhile out of the caches. */
    private val cacheMutex = Mutex()

    /**
     * Returns the color scheme of a cover, or null when the cover cannot be loaded.
     * @param forceRefresh Reads the cover again instead of using a cached scheme or image.
     */
    suspend fun getOrGenerateColorScheme(
        albumArtUri: String,
        paletteStyle: AlbumArtPaletteStyle,
        colorAccuracyLevel: Int = AlbumArtColorAccuracy.DEFAULT,
        forceRefresh: Boolean = false
    ): ColorSchemePair? = traceAsyncSection("ColorSchemeProcessor.getOrGenerate") {
        schemeFor(albumArtUri, paletteStyle, colorAccuracyLevel, persist = true, forceRefresh = forceRefresh)
    }

    /** The color scheme of a cover if it was made before, or null. Never loads the cover. */
    suspend fun getCachedColorScheme(
        albumArtUri: String,
        paletteStyle: AlbumArtPaletteStyle,
        colorAccuracyLevel: Int = AlbumArtColorAccuracy.DEFAULT
    ): ColorSchemePair? {
        val key = schemeKey(albumArtUri, paletteStyle, AlbumArtColorAccuracy.clamp(colorAccuracyLevel))
        return memoryCache.get(key)
            ?: albumArtThemeDao.getThemeByUriAndStyle(key.artworkUri, key.style)?.let(::mapEntityToColorSchemePair)
    }

    /** Like [getOrGenerateColorScheme], but leaves the stored scheme of the cover alone. */
    suspend fun getPreviewColorScheme(
        albumArtUri: String,
        paletteStyle: AlbumArtPaletteStyle,
        colorAccuracyLevel: Int = AlbumArtColorAccuracy.DEFAULT
    ): ColorSchemePair? =
        schemeFor(albumArtUri, paletteStyle, colorAccuracyLevel, persist = false, forceRefresh = false)

    private suspend fun schemeFor(
        albumArtUri: String,
        paletteStyle: AlbumArtPaletteStyle,
        colorAccuracyLevel: Int,
        persist: Boolean,
        forceRefresh: Boolean
    ): ColorSchemePair? {
        val accuracy = AlbumArtColorAccuracy.clamp(colorAccuracyLevel)
        val key = schemeKey(albumArtUri, paletteStyle, accuracy)
        if (!forceRefresh) memoryCache.get(key)?.let { return it }

        return sharedWork.await(SchemeRequest(key, persist, forceRefresh)) { isRetired ->
            try {
                val stored = if (forceRefresh) {
                    null
                } else {
                    albumArtThemeDao.getThemeByUriAndStyle(key.artworkUri, key.style)
                }
                if (stored != null) {
                    mapEntityToColorSchemePair(stored)
                        .also { cacheScheme(key, it, persist = false, isRetired = isRetired) }
                } else {
                    generateScheme(key.artworkUri, paletteStyle, accuracy, forceRefresh)?.also {
                        cacheScheme(key, it, persist = persist, isRetired = isRetired, replaceOtherStyles = forceRefresh)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "No color scheme for %s", key.artworkUri)
                null
            }
        }
    }

    private fun schemeKey(albumArtUri: String, paletteStyle: AlbumArtPaletteStyle, accuracy: Int) = SchemeKey(
        artworkUri = SharedArtworkContentProvider.toInternalArtworkUri(albumArtUri, context.packageName),
        style = storedStyle(paletteStyle, accuracy)
    )

    private suspend fun generateScheme(
        artworkUri: String,
        paletteStyle: AlbumArtPaletteStyle,
        accuracy: Int,
        forceRefresh: Boolean
    ): ColorSchemePair? = traceAsyncSection("ColorSchemeProcessor.generate") {
        loadBitmapForColorExtraction(artworkUri, skipDiskCache = forceRefresh)?.let { bitmap ->
            val seed = extractSeedColor(bitmap, ColorExtractionConfig(accuracyLevel = accuracy))
            generateColorSchemeFromSeed(seedColor = seed, paletteStyle = paletteStyle)
        }
    }

    private suspend fun cacheScheme(
        key: SchemeKey,
        scheme: ColorSchemePair,
        persist: Boolean,
        isRetired: () -> Boolean,
        replaceOtherStyles: Boolean = false
    ) = cacheMutex.withLock {
        if (isRetired()) return@withLock
        if (replaceOtherStyles) {
            // The cover was read again; schemes of other styles were made from what it was before.
            albumArtThemeDao.deleteThemesByUris(listOf(key.artworkUri))
            memoryCache.snapshot().keys
                .filter { it.artworkUri == key.artworkUri }
                .forEach { memoryCache.remove(it) }
        }
        memoryCache.put(key, scheme)
        if (persist) albumArtThemeDao.insertTheme(mapColorSchemePairToEntity(key, scheme))
    }

    private suspend fun loadBitmapForColorExtraction(uri: String, skipDiskCache: Boolean): Bitmap? {
        val useDiskCache = !skipDiskCache && !LocalArtworkUri.isLocalArtworkUri(uri)
        val request = ImageRequest.Builder(context)
            .data(uri)
            .allowHardware(false)
            .size(Size(128, 128))
            .bitmapConfig(Bitmap.Config.ARGB_8888)
            // RGB_565 turns near-black covers green. Covers in the memory cache may use it.
            .allowRgb565(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(if (useDiskCache) CachePolicy.ENABLED else CachePolicy.DISABLED)
            .build()
        return context.imageLoader.execute(request).drawable?.toBitmap(config = Bitmap.Config.ARGB_8888)
    }

    fun clearMemoryCache() {
        memoryCache.evictAll()
    }

    /** Forgets the schemes of a cover whose image changed. */
    suspend fun invalidateScheme(uri: String) {
        val artworkUri = SharedArtworkContentProvider.toInternalArtworkUri(uri, context.packageName)
        cacheMutex.withLock {
            albumArtThemeDao.deleteThemesByUris(listOf(artworkUri))
            forgetSchemes { it == artworkUri }
        }
    }

    /** Retire only local palettes; extraction resumes lazily for visible/current artwork. */
    suspend fun invalidateLocalArtworkSchemes() {
        cacheMutex.withLock {
            albumArtThemeDao.deleteLocalArtworkThemes()
            forgetSchemes(LocalArtworkUri::isLocalArtworkUri)
        }
    }

    /** Deletes the stored schemes of covers that left the library and of older algorithm versions. */
    suspend fun deleteUnusedSchemes() {
        albumArtThemeDao.deleteUnusedThemes(CACHE_ALGORITHM_VERSION)
    }

    /** Call it after deleting the stored schemes: a run that read one of them has to be retired too. */
    private fun forgetSchemes(matchesUri: (String) -> Boolean) {
        sharedWork.retire { matchesUri(it.key.artworkUri) }
        memoryCache.snapshot().keys
            .filter { matchesUri(it.artworkUri) }
            .forEach { memoryCache.remove(it) }
    }

    private fun mapColorSchemePairToEntity(
        key: SchemeKey,
        pair: ColorSchemePair
    ): AlbumArtThemeEntity {
        fun mapScheme(cs: ColorScheme) = StoredColorSchemeValues(
            primary = cs.primary.toHexString(),
            onPrimary = cs.onPrimary.toHexString(),
            primaryContainer = cs.primaryContainer.toHexString(),
            onPrimaryContainer = cs.onPrimaryContainer.toHexString(),
            secondary = cs.secondary.toHexString(),
            onSecondary = cs.onSecondary.toHexString(),
            secondaryContainer = cs.secondaryContainer.toHexString(),
            onSecondaryContainer = cs.onSecondaryContainer.toHexString(),
            tertiary = cs.tertiary.toHexString(),
            onTertiary = cs.onTertiary.toHexString(),
            tertiaryContainer = cs.tertiaryContainer.toHexString(),
            onTertiaryContainer = cs.onTertiaryContainer.toHexString(),
            background = cs.background.toHexString(),
            onBackground = cs.onBackground.toHexString(),
            surface = cs.surface.toHexString(),
            onSurface = cs.onSurface.toHexString(),
            surfaceVariant = cs.surfaceVariant.toHexString(),
            onSurfaceVariant = cs.onSurfaceVariant.toHexString(),
            error = cs.error.toHexString(),
            onError = cs.onError.toHexString(),
            outline = cs.outline.toHexString(),
            errorContainer = cs.errorContainer.toHexString(),
            onErrorContainer = cs.onErrorContainer.toHexString(),
            inversePrimary = cs.inversePrimary.toHexString(),
            inverseSurface = cs.inverseSurface.toHexString(),
            inverseOnSurface = cs.inverseOnSurface.toHexString(),
            surfaceTint = cs.surfaceTint.toHexString(),
            outlineVariant = cs.outlineVariant.toHexString(),
            scrim = cs.scrim.toHexString(),
            surfaceBright = cs.surfaceBright.toHexString(),
            surfaceDim = cs.surfaceDim.toHexString(),
            surfaceContainer = cs.surfaceContainer.toHexString(),
            surfaceContainerHigh = cs.surfaceContainerHigh.toHexString(),
            surfaceContainerHighest = cs.surfaceContainerHighest.toHexString(),
            surfaceContainerLow = cs.surfaceContainerLow.toHexString(),
            surfaceContainerLowest = cs.surfaceContainerLowest.toHexString(),
            primaryFixed = cs.primaryFixed.toHexString(),
            primaryFixedDim = cs.primaryFixedDim.toHexString(),
            onPrimaryFixed = cs.onPrimaryFixed.toHexString(),
            onPrimaryFixedVariant = cs.onPrimaryFixedVariant.toHexString(),
            secondaryFixed = cs.secondaryFixed.toHexString(),
            secondaryFixedDim = cs.secondaryFixedDim.toHexString(),
            onSecondaryFixed = cs.onSecondaryFixed.toHexString(),
            onSecondaryFixedVariant = cs.onSecondaryFixedVariant.toHexString(),
            tertiaryFixed = cs.tertiaryFixed.toHexString(),
            tertiaryFixedDim = cs.tertiaryFixedDim.toHexString(),
            onTertiaryFixed = cs.onTertiaryFixed.toHexString(),
            onTertiaryFixedVariant = cs.onTertiaryFixedVariant.toHexString()
        )
        return AlbumArtThemeEntity(
            albumArtUriString = key.artworkUri,
            paletteStyle = key.style,
            lightThemeValues = mapScheme(pair.light),
            darkThemeValues = mapScheme(pair.dark)
        )
    }

    private fun mapEntityToColorSchemePair(entity: AlbumArtThemeEntity): ColorSchemePair {
        fun mapStored(sv: StoredColorSchemeValues) = ColorScheme(
            primary = sv.primary.toComposeColor(),
            onPrimary = sv.onPrimary.toComposeColor(),
            primaryContainer = sv.primaryContainer.toComposeColor(),
            onPrimaryContainer = sv.onPrimaryContainer.toComposeColor(),
            inversePrimary = sv.inversePrimary.toComposeColor(),
            secondary = sv.secondary.toComposeColor(),
            onSecondary = sv.onSecondary.toComposeColor(),
            secondaryContainer = sv.secondaryContainer.toComposeColor(),
            onSecondaryContainer = sv.onSecondaryContainer.toComposeColor(),
            tertiary = sv.tertiary.toComposeColor(),
            onTertiary = sv.onTertiary.toComposeColor(),
            tertiaryContainer = sv.tertiaryContainer.toComposeColor(),
            onTertiaryContainer = sv.onTertiaryContainer.toComposeColor(),
            background = sv.background.toComposeColor(),
            onBackground = sv.onBackground.toComposeColor(),
            surface = sv.surface.toComposeColor(),
            onSurface = sv.onSurface.toComposeColor(),
            surfaceVariant = sv.surfaceVariant.toComposeColor(),
            onSurfaceVariant = sv.onSurfaceVariant.toComposeColor(),
            error = sv.error.toComposeColor(),
            onError = sv.onError.toComposeColor(),
            outline = sv.outline.toComposeColor(),
            errorContainer = sv.errorContainer.toComposeColor(),
            onErrorContainer = sv.onErrorContainer.toComposeColor(),
            inverseSurface = sv.inverseSurface.toComposeColor(),
            inverseOnSurface = sv.inverseOnSurface.toComposeColor(),
            surfaceTint = sv.surfaceTint.toComposeColor(),
            outlineVariant = sv.outlineVariant.toComposeColor(),
            scrim = sv.scrim.toComposeColor(),
            surfaceBright = sv.surfaceBright.toComposeColor(),
            surfaceDim = sv.surfaceDim.toComposeColor(),
            surfaceContainer = sv.surfaceContainer.toComposeColor(),
            surfaceContainerHigh = sv.surfaceContainerHigh.toComposeColor(),
            surfaceContainerHighest = sv.surfaceContainerHighest.toComposeColor(),
            surfaceContainerLow = sv.surfaceContainerLow.toComposeColor(),
            surfaceContainerLowest = sv.surfaceContainerLowest.toComposeColor(),
            primaryFixed = sv.primaryFixed.toComposeColor(),
            primaryFixedDim = sv.primaryFixedDim.toComposeColor(),
            onPrimaryFixed = sv.onPrimaryFixed.toComposeColor(),
            onPrimaryFixedVariant = sv.onPrimaryFixedVariant.toComposeColor(),
            secondaryFixed = sv.secondaryFixed.toComposeColor(),
            secondaryFixedDim = sv.secondaryFixedDim.toComposeColor(),
            onSecondaryFixed = sv.onSecondaryFixed.toComposeColor(),
            onSecondaryFixedVariant = sv.onSecondaryFixedVariant.toComposeColor(),
            tertiaryFixed = sv.tertiaryFixed.toComposeColor(),
            tertiaryFixedDim = sv.tertiaryFixedDim.toComposeColor(),
            onTertiaryFixed = sv.onTertiaryFixed.toComposeColor(),
            onTertiaryFixedVariant = sv.onTertiaryFixedVariant.toComposeColor()
        )
        return ColorSchemePair(
            light = mapStored(entity.lightThemeValues),
            dark = mapStored(entity.darkThemeValues)
        )
    }

    private fun Color.toHexString(): String {
        return String.format("#%08X", toArgb())
    }

    private fun storedStyle(paletteStyle: AlbumArtPaletteStyle, accuracy: Int): String =
        "${paletteStyle.storageKey}|accuracy_$accuracy|$CACHE_ALGORITHM_VERSION"

    private companion object {
        /** Bump it when the same cover would get other colors. */
        const val CACHE_ALGORITHM_VERSION = "algo_v8"
    }
}
