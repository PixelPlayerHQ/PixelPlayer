package com.pixel.player.utils

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Manages album art cache with LRU eviction policy.
 * 
 * Features:
 * - Configurable max cache size (default 200MB)
 * - Measures the folder only after enough new covers were written, not on every write
 * - LRU eviction based on file lastModified timestamp
 * - Cleanup of orphaned cache files for deleted songs
 * - Thread-safe operations
 */
object AlbumArtCacheManager {
    
    private const val TAG = "AlbumArtCacheManager"
    
    /**
     * Prefix for album art cache files
     */
    private const val CACHE_PREFIX = "song_art_"
    
    /**
     * Suffix for "no art" marker files
     */
    private const val NO_ART_SUFFIX = "_no.jpg"
    
    /** A cache over its limit is cleaned down to this percentage of it. */
    private const val TARGET_PERCENT = 90
    
    /**
     * The folder is measured again after this fraction of the limit has been written, so the cache
     * can exceed its limit by at most that much.
     */
    private const val CHECK_INTERVAL_DIVISOR = 20

    /**
     * Mutex to prevent concurrent cleanup operations
     */
    private val cleanupMutex = Mutex()

    /**
     * Bytes that may still be written before the folder has to be measured. Starts at zero because
     * the size left behind by the previous process is unknown.
     */
    private val bytesUntilCheck = AtomicLong()

    @Volatile
    var configuredCacheLimitMb: Long = 200L
        set(value) {
            if (field == value) return
            field = value
            bytesUntilCheck.set(0L)
        }

    private data class CacheEvictionCandidate(
        val file: File,
        val lastModifiedSnapshot: Long,
        val absolutePathSnapshot: String
    )
    
    /**
     * Accounts for a cover of [sizeBytes] just written to the cache. When enough has been written
     * since the last check, measures the folder and, if it exceeds [configuredCacheLimitMb],
     * removes the least recently used files.
     *
     * @param context Application context
     * @return Number of files deleted, or 0 if no cleanup was needed
     */
    suspend fun onCoverCached(context: Context, sizeBytes: Long): Int {
        if (bytesUntilCheck.addAndGet(-sizeBytes) > 0L) return 0
        return withContext(Dispatchers.IO) { cleanCacheIfOverLimit(context) }
    }

    /** Changes the limit and removes what no longer fits. Returns the number of files deleted. */
    suspend fun applyLimit(context: Context, limitMb: Long): Int {
        configuredCacheLimitMb = limitMb
        return withContext(Dispatchers.IO) { cleanCacheIfOverLimit(context) }
    }

    private suspend fun cleanCacheIfOverLimit(context: Context): Int =
        cleanupMutex.withLock {
            // Another write measured the folder while this one waited.
            if (bytesUntilCheck.get() > 0L) return@withLock 0

            val maxCacheSizeBytes = configuredCacheLimitMb * 1024 * 1024
            val artFiles = getAlbumArtFiles(AlbumArtUtils.getAlbumArtDir(context))
            val currentSize = artFiles.sumOf { it.length() }

            if (currentSize <= maxCacheSizeBytes) {
                bytesUntilCheck.set(maxCacheSizeBytes / CHECK_INTERVAL_DIVISOR)
                return@withLock 0
            }
            
            Timber.tag(TAG).d("Cache size ${currentSize / 1024 / 1024}MB exceeds limit, cleaning...")
            
            val filesToDelete = snapshotFilesForCleanup(
                artFiles = artFiles,
                bytesToFree = currentSize - maxCacheSizeBytes * TARGET_PERCENT / 100
            )
            
            var deletedCount = 0
            var freedBytes = 0L
            
            for (file in filesToDelete) {
                val size = file.length()
                if (file.delete()) {
                    deletedCount++
                    freedBytes += size
                }
            }
            
            // Still over the limit, because files could not be deleted: try again with the next write.
            bytesUntilCheck.set(
                if (currentSize - freedBytes > maxCacheSizeBytes) 0L else maxCacheSizeBytes / CHECK_INTERVAL_DIVISOR
            )
            
            Timber.tag(TAG).d("Cleaned $deletedCount files, freed ${freedBytes / 1024}KB")
            
            deletedCount
        }
    
    /**
     * Cleans orphaned cache files: those of songs that no longer exist and those of no use any
     * more, from an older cache version or an interrupted write.
     * Should be called after sync operations.
     * 
     * @param context Application context
     * @param validSongIds Set of song IDs that still exist in the library
     * @return Number of orphaned files deleted
     */
    suspend fun cleanOrphanedCacheFiles(
        context: Context,
        validSongIds: Set<Long>
    ): Int = withContext(Dispatchers.IO) {
        cleanupMutex.withLock {
            val cacheDir = AlbumArtUtils.getAlbumArtDir(context)
            val allArtFiles = getAllAlbumArtRelatedFiles(cacheDir)
            
            if (allArtFiles.isEmpty()) {
                return@withLock 0
            }
            
            var deletedCount = 0
            
            for (file in allArtFiles) {
                val songId = extractSongIdFromFilename(file.name)
                val isOrphaned = songId != null && songId !in validSongIds
                if (isOrphaned || AlbumArtUtils.isObsoleteCacheFile(file)) {
                    if (file.delete()) {
                        deletedCount++
                    }
                }
            }
            
            if (deletedCount > 0) {
                Timber.tag(TAG).d("Cleaned $deletedCount orphaned album art files")
            }
            
            deletedCount
        }
    }
    
    /**
     * Gets the current cache size in bytes.
     * 
     * @param context Application context
     * @return Total size of album art cache in bytes
     */
    suspend fun getCacheSizeBytes(context: Context): Long = withContext(Dispatchers.IO) {
        getAlbumArtFiles(AlbumArtUtils.getAlbumArtDir(context)).sumOf { it.length() }
    }
    
    /**
     * Gets the current cache size in a human-readable format.
     * 
     * @param context Application context
     * @return Cache size as "X.X MB" string
     */
    suspend fun getCacheSizeFormatted(context: Context): String {
        val bytes = getCacheSizeBytes(context)
        val mb = bytes.toDouble() / (1024 * 1024)
        return String.format(Locale.US, "%.1f MB", mb)
    }
    
    /**
     * Gets the number of cached album art files.
     * 
     * @param context Application context
     * @return Number of cached files
     */
    fun getCachedFileCount(context: Context): Int {
        return getAlbumArtFiles(AlbumArtUtils.getAlbumArtDir(context)).size
    }
    
    /**
     * Clears all album art cache files.
     * 
     * @param context Application context
     * @return Number of files deleted
     */
    suspend fun clearAllCache(context: Context): Int = withContext(Dispatchers.IO) {
        cleanupMutex.withLock {
            val files = getAllAlbumArtRelatedFiles(AlbumArtUtils.getAlbumArtDir(context))
            var deletedCount = 0
            
            for (file in files) {
                if (file.delete()) {
                    deletedCount++
                }
            }
            
            Timber.tag(TAG).d("Cleared all album art cache: $deletedCount files")
            deletedCount
        }
    }
    
    /**
     * Gets all album art cache files (excluding "no art" markers).
     */
    private fun getAlbumArtFiles(cacheDir: File): List<File> {
        return cacheDir.listFiles { file ->
            file.isFile &&
            file.name.startsWith(CACHE_PREFIX) &&
            !file.name.contains(NO_ART_SUFFIX)
        }?.toList() ?: emptyList()
    }

    /** The oldest of [artFiles] that together hold at least [bytesToFree]. */
    internal fun snapshotFilesForCleanup(
        artFiles: List<File>,
        bytesToFree: Long
    ): List<File> {
        var freedBytes = 0L
        return artFiles.asSequence()
            .map { file ->
                CacheEvictionCandidate(
                    file = file,
                    lastModifiedSnapshot = file.lastModified(),
                    absolutePathSnapshot = file.absolutePath
                )
            }
            .sortedWith(
                compareBy<CacheEvictionCandidate> { it.lastModifiedSnapshot }
                    .thenBy { it.absolutePathSnapshot }
            )
            .map(CacheEvictionCandidate::file)
            .takeWhile { file -> (freedBytes < bytesToFree).also { freedBytes += file.length() } }
            .toList()
    }
    
    /**
     * Gets all album art related files (including "no art" markers).
     */
    private fun getAllAlbumArtRelatedFiles(cacheDir: File): List<File> {
        return cacheDir.listFiles { file ->
            file.isFile && file.name.startsWith(CACHE_PREFIX)
        }?.toList() ?: emptyList()
    }
    
    /**
     * Extracts song ID from cache filename.
     * Handles formats: "song_art_123.jpg" and "song_art_123_no.jpg"
     * 
     * @param filename The filename to parse
     * @return Song ID or null if parsing fails
     */
    private fun extractSongIdFromFilename(filename: String): Long? {
        return try {
            val withoutPrefix = filename.removePrefix(CACHE_PREFIX)
            
            val idPart = withoutPrefix
                .substringBefore("_")
                .substringBefore(".")
            
            idPart.toLongOrNull()
        } catch (e: Exception) {
            null
        }
    }
}
