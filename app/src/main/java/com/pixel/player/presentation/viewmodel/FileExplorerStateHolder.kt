package com.pixel.player.presentation.viewmodel

import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.utils.DirectoryRuleResolver
import com.pixel.player.utils.StorageInfo
import com.pixel.player.utils.StorageUtils
import com.pixel.player.utils.buildLocalAudioSelection
import com.pixel.player.utils.foldedNameOrder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

data class DirectoryEntry(
    val file: File,
    val directAudioCount: Int,
    val totalAudioCount: Int,
    val canonicalPath: String,
    val displayName: String? = null,
    val isBlocked: Boolean = false
)

/**
 * The folder the explorer lists. [entries] is null until they are read. Both change together, so a
 * folder is never drawn with the entries of another one.
 */
data class DirectoryListing(
    val path: File,
    val entries: ImmutableList<DirectoryEntry>? = null
)

internal data class RawDirectoryEntry(
    val file: File,
    val directAudioCount: Int,
    val totalAudioCount: Int,
    val canonicalPath: String,
    val displayName: String? = null
)

internal fun mergeDirectoryEntryLists(
    filesystemEntries: List<RawDirectoryEntry>,
    mediaStoreEntries: List<RawDirectoryEntry>
): List<RawDirectoryEntry> {
    val merged = linkedMapOf<String, RawDirectoryEntry>()

    filesystemEntries.forEach { entry ->
        merged[entry.canonicalPath] = entry
    }

    mediaStoreEntries.forEach { mediaEntry ->
        val existing = merged[mediaEntry.canonicalPath]
        merged[mediaEntry.canonicalPath] =
            if (existing == null) {
                mediaEntry
            } else {
                mediaEntry.copy(displayName = mediaEntry.displayName ?: existing.displayName)
            }
    }

    return merged.values.sortedWith(compareBy(foldedNameOrder()) { it.file.name })
}

private data class RawDirectoryListing(
    val path: File,
    val entries: List<RawDirectoryEntry>? = null
)

private data class MediaStoreDirectoryIndex(
    /** The storages the index covers. */
    val storageRoots: List<String>,
    val childrenByParent: Map<String, Set<String>>,
    val directAudioCountByPath: Map<String, Int>,
    val totalAudioCountByPath: Map<String, Int>
)

@OptIn(ExperimentalCoroutinesApi::class)
class FileExplorerStateHolder(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val scope: CoroutineScope,
    private val context: Context,
    initialRoot: File = Environment.getExternalStorageDirectory()
) {

    private var visibleRoot: File = initialRoot
    private var rootCanonicalPath: String = normalizePath(visibleRoot)

    private val _availableStorages = MutableStateFlow<ImmutableList<StorageInfo>>(persistentListOf())
    val availableStorages: StateFlow<ImmutableList<StorageInfo>> = _availableStorages.asStateFlow()

    private val _selectedStorageIndex = MutableStateFlow(0)
    val selectedStorageIndex: StateFlow<Int> = _selectedStorageIndex.asStateFlow()

    private val directoryChildrenCache = ConcurrentHashMap<String, List<RawDirectoryEntry>>()
    private val prefetchedDirectoryKeys = ConcurrentHashMap.newKeySet<String>()
    private val resolvedDirectoryKeys = ConcurrentHashMap.newKeySet<String>()

    private val _currentPath = MutableStateFlow(visibleRoot)
    val currentPath: StateFlow<File> = _currentPath.asStateFlow()

    private val _rawDirectory = MutableStateFlow(RawDirectoryListing(visibleRoot))

    private val _allowedDirectories = MutableStateFlow<Set<String>>(emptySet())
    private val _blockedDirectories = MutableStateFlow<Set<String>>(emptySet())

    /** Rule changes that are still being written; until then the stored rules are older than ours. */
    private var pendingRuleWrites = 0

    private var isPrimingExplorer = false

    private val _isExplorerReady = MutableStateFlow(false)
    val isExplorerReady: StateFlow<Boolean> = _isExplorerReady.asStateFlow()

    private val _directory = MutableStateFlow(DirectoryListing(visibleRoot))
    val directory: StateFlow<DirectoryListing> = _directory.asStateFlow()

    // Flat list of every folder under the current storage root that directly holds audio,
    // so exclusions can be toggled without drilling through the tree.
    private val _rawAllAudioFolders = MutableStateFlow<List<RawDirectoryEntry>>(emptyList())
    private val _allAudioFolders = MutableStateFlow<ImmutableList<DirectoryEntry>>(persistentListOf())
    val allAudioFolders: StateFlow<ImmutableList<DirectoryEntry>> = _allAudioFolders.asStateFlow()

    private val _isLoadingAllAudioFolders = MutableStateFlow(false)
    val isLoadingAllAudioFolders: StateFlow<Boolean> = _isLoadingAllAudioFolders.asStateFlow()
    private var allAudioFoldersJob: Job? = null
    private var allAudioFoldersGeneration = 0

    private val mapperDispatcher = Dispatchers.Default
    private val prefetchDispatcher = Dispatchers.IO.limitedParallelism(2)
    private val loadMutex = Mutex()
    private val mediaStoreIndexMutex = Mutex()
    private var loadJob: Job? = null
    private val countEnrichmentJobs = ConcurrentHashMap<String, Job>()
    @Volatile
    private var mediaStoreDirectoryIndex: MediaStoreDirectoryIndex? = null

    companion object {
        private const val PREFETCH_CHILDREN_LIMIT = 8
        private const val UNKNOWN_AUDIO_COUNT = -1
    }

    init {
        combine(
            userPreferencesRepository.allowedDirectoriesFlow,
            userPreferencesRepository.blockedDirectoriesFlow
        ) { allowed, blocked ->
            Pair(allowed, blocked)
        }
            .onEach { (allowed, blocked) ->
                if (pendingRuleWrites == 0) {
                    _allowedDirectories.value = allowed.map(::normalizePath).toSet()
                    _blockedDirectories.value = blocked.map(::normalizePath).toSet()
                }
            }
            .launchIn(scope)

        combine(
            _rawDirectory,
            _allowedDirectories,
            _blockedDirectories
        ) { rawDirectory, allowed, blocked ->
            Triple(rawDirectory, allowed, blocked)
        }
            .mapLatest { (rawDirectory, allowed, blocked) ->
                val resolver = DirectoryRuleResolver(allowed, blocked)
                DirectoryListing(
                    path = rawDirectory.path,
                    entries = rawDirectory.entries?.map { raw ->
                        DirectoryEntry(
                            file = raw.file,
                            directAudioCount = raw.directAudioCount,
                            totalAudioCount = raw.totalAudioCount,
                            canonicalPath = raw.canonicalPath,
                            displayName = raw.displayName,
                            isBlocked = resolver.isBlocked(raw.canonicalPath)
                        )
                    }?.toImmutableList()
                )
            }
            .flowOn(mapperDispatcher)
            .onEach { _directory.value = it }
            .launchIn(scope)

        combine(
            _rawAllAudioFolders,
            _allowedDirectories,
            _blockedDirectories
        ) { rawEntries, allowed, blocked ->
            val resolver = DirectoryRuleResolver(allowed, blocked)
            rawEntries.map { raw ->
                DirectoryEntry(
                    file = raw.file,
                    directAudioCount = raw.directAudioCount,
                    totalAudioCount = raw.totalAudioCount,
                    canonicalPath = raw.canonicalPath,
                    displayName = raw.displayName,
                    isBlocked = resolver.isBlocked(raw.canonicalPath)
                )
            }.toImmutableList()
        }
            .flowOn(mapperDispatcher)
            .onEach { _allAudioFolders.value = it }
            .launchIn(scope)
    }

    /**
     * Reads the storages again: a card or a USB drive can come and go while the explorer is open.
     * The shown one stays selected by its path; when it is gone, the first one is opened.
     */
    private suspend fun refreshAvailableStorages() {
        val storages = withContext(Dispatchers.IO) { StorageUtils.getAvailableStorages(context) }.toImmutableList()
        _availableStorages.value = storages
        val indexedRoots = mediaStoreDirectoryIndex?.storageRoots
        if (indexedRoots != null && indexedRoots != storages.map { normalizePath(it.path) }) forgetDirectories()

        val shownIndex = storages.indexOfFirst { it.path == visibleRoot }
        when {
            shownIndex >= 0 -> _selectedStorageIndex.value = shownIndex
            storages.isNotEmpty() -> openStorage(storages, 0)
        }
    }

    fun selectStorage(index: Int) {
        val storages = _availableStorages.value
        if (index < 0 || index >= storages.size) return

        openStorage(storages, index)
        loadDirectory(visibleRoot)
        if (_rawAllAudioFolders.value.isNotEmpty() || allAudioFoldersJob?.isActive == true) {
            loadAllAudioFolders()
        }
    }

    private fun openStorage(storages: List<StorageInfo>, index: Int) {
        _selectedStorageIndex.value = index
        visibleRoot = storages[index].path
        rootCanonicalPath = normalizePath(visibleRoot)
        _currentPath.value = visibleRoot
    }

    /**
     * Builds the flat "all subfolders" list from the MediaStore audio index: every folder
     * below the selected storage root that directly contains at least one track.
     */
    fun loadAllAudioFolders(forceRefresh: Boolean = false): Job {
        allAudioFoldersJob?.cancel()
        val generation = ++allAudioFoldersGeneration
        if (forceRefresh || _rawAllAudioFolders.value.isEmpty()) {
            _isLoadingAllAudioFolders.value = true
        }
        val job = scope.launch {
            try {
                if (forceRefresh) {
                    refreshAvailableStorages()
                    if (_rawDirectory.value.path != _currentPath.value) loadDirectory(_currentPath.value)
                }
                val root = rootCanonicalPath
                val index = getOrBuildMediaStoreDirectoryIndex(forceRefresh)
                val entries = withContext(mapperDispatcher) {
                    index.directAudioCountByPath
                        .asSequence()
                        .filter { (path, count) -> count > 0 && (path == root || path.startsWith("$root/")) }
                        .map { (path, count) ->
                            RawDirectoryEntry(
                                file = File(path),
                                directAudioCount = count,
                                totalAudioCount = index.totalAudioCountByPath[path] ?: count,
                                canonicalPath = path
                            )
                        }
                        .sortedWith(compareBy<RawDirectoryEntry, String>(foldedNameOrder()) { it.file.name }.thenBy { it.canonicalPath.lowercase() })
                        .toList()
                }
                _rawAllAudioFolders.value = entries
            } finally {
                // A cancelled older load must not clear the flag a newer one just raised.
                if (generation == allAudioFoldersGeneration) {
                    _isLoadingAllAudioFolders.value = false
                }
            }
        }
        allAudioFoldersJob = job
        return job
    }

    /** Reads the storages and the current folder again. */
    fun refreshCurrentDirectory(): Job =
        startLoading(_currentPath.value, forceRefresh = true, refreshStorages = true)

    fun loadDirectory(file: File): Job =
        startLoading(file, forceRefresh = false, refreshStorages = false)

    private fun startLoading(file: File, forceRefresh: Boolean, refreshStorages: Boolean): Job {
        loadJob?.cancel()
        val target = if (file.isDirectory) file else visibleRoot
        _currentPath.value = target
        _rawDirectory.value = RawDirectoryListing(
            path = target,
            entries = if (forceRefresh) null else cachedEntries(normalizePath(target))
        )
        val job = scope.launch {
            // Can move on to another storage, so the folder is taken from the current path below.
            if (refreshStorages) refreshAvailableStorages()
            loadMutex.withLock {
                loadDirectoryInternal(_currentPath.value, forceRefresh)
            }
        }
        loadJob = job
        return job
    }

    fun primeExplorerRoot(): Job? {
        val cachedRootEntries = directoryChildrenCache[rootCanonicalPath]
        if (_isExplorerReady.value && !cachedRootEntries.isNullOrEmpty()) return null
        if (isPrimingExplorer) return null

        isPrimingExplorer = true
        _rawDirectory.value = RawDirectoryListing(visibleRoot)
        return scope.launch {
            try {
                loadMutex.withLock {
                    loadDirectoryInternal(visibleRoot, forceRefresh = false)
                }
            } finally {
                isPrimingExplorer = false
            }
        }
    }

    fun openExplorerRoot(): Job {
        val cachedRootEntries = directoryChildrenCache[rootCanonicalPath]
        return startLoading(
            visibleRoot,
            forceRefresh = cachedRootEntries.isNullOrEmpty(),
            refreshStorages = true
        )
    }

    fun navigateUp() {
        val current = _currentPath.value
        val parent = current.parentFile ?: return
        val parentCanonical = runCatching { parent.canonicalPath }.getOrNull()
        val isAboveRoot = parentCanonical?.startsWith(rootCanonicalPath) == false

        if (isAboveRoot || current.path == visibleRoot.path) {
            loadDirectory(visibleRoot)
        } else {
            loadDirectory(parent)
        }
    }

    suspend fun toggleDirectoryAllowed(file: File) {
        val currentAllowed = _allowedDirectories.value.toMutableSet()
        val currentBlocked = _blockedDirectories.value.toMutableSet()
        val path = normalizePath(file)

        val isEffectivelyBlocked = DirectoryRuleResolver(currentAllowed, currentBlocked).isBlocked(path)

        val isExplicitlyBlocked = currentBlocked.contains(path)

        if (isEffectivelyBlocked) {
            currentBlocked.remove(path)

            if (isExplicitlyBlocked) {
                currentAllowed.removeAll { it.startsWith("$path/") }
            }

            val resolver = DirectoryRuleResolver(currentAllowed, currentBlocked)
            if (resolver.isBlocked(path)) {
               currentAllowed.add(path)
            } else {
               currentAllowed.remove(path)
            }

            saveRules(currentAllowed, currentBlocked)
            return
        }

        currentBlocked.removeAll { it.startsWith("$path/") }
        currentAllowed.removeAll { it == path || it.startsWith("$path/") }
        
        currentBlocked.add(path)
        saveRules(currentAllowed, currentBlocked)
    }

    /** Shows the rules at once and stores them. Called on the main thread, in the order of the taps. */
    private suspend fun saveRules(allowed: Set<String>, blocked: Set<String>) {
        _allowedDirectories.value = allowed
        _blockedDirectories.value = blocked
        pendingRuleWrites++
        try {
            userPreferencesRepository.updateDirectorySelections(allowed, blocked)
        } finally {
            pendingRuleWrites--
        }
    }

    private fun forgetDirectories() {
        directoryChildrenCache.clear()
        prefetchedDirectoryKeys.clear()
        resolvedDirectoryKeys.clear()
        mediaStoreDirectoryIndex = null
    }

    /** The entries read before, or null when they have to be read: an empty list may only be unfinished. */
    private fun cachedEntries(directoryKey: String): List<RawDirectoryEntry>? =
        directoryChildrenCache[directoryKey]?.takeIf { it.isNotEmpty() || directoryKey in resolvedDirectoryKeys }

    private suspend fun loadDirectoryInternal(file: File, forceRefresh: Boolean) {
        val target = if (file.isDirectory) file else visibleRoot
        val targetKey = normalizePath(target)

        if (forceRefresh) forgetDirectories()
        _currentPath.value = target

        val cachedEntries = cachedEntries(targetKey)
        if (cachedEntries != null) {
            _rawDirectory.value = RawDirectoryListing(target, cachedEntries)
            _isExplorerReady.value = true
            enrichDirectoryEntries(target, cachedEntries, forceRefresh)
            prefetchChildDirectories(cachedEntries)
            return
        }

        _rawDirectory.value = RawDirectoryListing(target)

        // Build (or reuse) the MediaStore audio index up front so the list only ever
        // contains directories that actually hold audio at some level. The plain
        // filesystem listing would otherwise surface every folder, including ones
        // without any audio. This index is the authoritative source of "music folders".
        val index = getOrBuildMediaStoreDirectoryIndex(forceRefresh)
        val immediateEntries = listImmediateDirectoryEntries(target, index)
        val resultEntries = immediateEntries.ifEmpty {
            computeDirectoryEntriesFromMediaStore(target, index)
        }
        directoryChildrenCache[targetKey] = resultEntries
        resolvedDirectoryKeys.add(targetKey)

        _rawDirectory.value = RawDirectoryListing(target, resultEntries)
        _isExplorerReady.value = true
        // The index is already fresh, so enrichment only needs to merge in any audio
        // folders the filesystem listing could not enumerate (no forced rebuild needed).
        enrichDirectoryEntries(target, resultEntries, forceRefresh = false)
        prefetchChildDirectories(resultEntries)
    }

    private suspend fun listImmediateDirectoryEntries(
        target: File,
        index: MediaStoreDirectoryIndex?
    ): List<RawDirectoryEntry> =
        withContext(Dispatchers.IO) {
            val resolvedIndex = index ?: mediaStoreDirectoryIndex
            runCatching {
                target.listFiles()
                    ?.asSequence()
                    ?.filter { it.isDirectory && !it.isHidden }
                    ?.mapNotNull { child ->
                        val childKey = normalizePath(child)
                        // Keep only folders that contain audio (directly or in any
                        // descendant). A directory present in the index always has at
                        // least one audio file somewhere below it. When the index isn't
                        // available yet we can't decide, so we keep the entry and let
                        // enrichment prune it once the index is ready.
                        if (resolvedIndex != null &&
                            !resolvedIndex.totalAudioCountByPath.containsKey(childKey)
                        ) {
                            return@mapNotNull null
                        }
                        RawDirectoryEntry(
                            file = child,
                            directAudioCount = resolvedIndex?.directAudioCountByPath?.get(childKey)
                                ?: UNKNOWN_AUDIO_COUNT,
                            totalAudioCount = resolvedIndex?.totalAudioCountByPath?.get(childKey)
                                ?: UNKNOWN_AUDIO_COUNT,
                            canonicalPath = childKey
                        )
                    }
                    ?.sortedWith(compareBy(foldedNameOrder()) { it.file.name })
                    ?.toList()
                    ?: emptyList()
            }.getOrElse { emptyList() }
        }

    private fun computeDirectoryEntriesFromMediaStore(
        target: File,
        index: MediaStoreDirectoryIndex
    ): List<RawDirectoryEntry> {
        val targetKey = normalizePath(target)
        val childPaths = index.childrenByParent[targetKey].orEmpty()

        return childPaths
            .map { childPath ->
                RawDirectoryEntry(
                    file = File(childPath),
                    directAudioCount = index.directAudioCountByPath[childPath] ?: 0,
                    totalAudioCount = index.totalAudioCountByPath[childPath] ?: 0,
                    canonicalPath = childPath
                )
            }
            .sortedWith(compareBy(foldedNameOrder()) { it.file.name })
    }

    private fun enrichDirectoryEntries(
        target: File,
        currentEntries: List<RawDirectoryEntry>,
        forceRefresh: Boolean
    ) {
        if (currentEntries.isEmpty() && mediaStoreDirectoryIndex == null) return

        val targetKey = normalizePath(target)

        countEnrichmentJobs[targetKey]?.cancel()
        countEnrichmentJobs[targetKey] = scope.launch(prefetchDispatcher) {
            try {
                val index = getOrBuildMediaStoreDirectoryIndex(forceRefresh)
                val mediaStoreEntries = index.childrenByParent[targetKey].orEmpty()
                    .map { childPath ->
                        RawDirectoryEntry(
                            file = File(childPath),
                            directAudioCount = index.directAudioCountByPath[childPath] ?: 0,
                            totalAudioCount = index.totalAudioCountByPath[childPath] ?: 0,
                            canonicalPath = childPath
                        )
                    }
                    .sortedWith(compareBy(foldedNameOrder()) { it.file.name })
                val enrichedEntries = mergeDirectoryEntryLists(
                    filesystemEntries = currentEntries,
                    mediaStoreEntries = mediaStoreEntries
                )

                directoryChildrenCache[targetKey] = enrichedEntries
                resolvedDirectoryKeys.add(targetKey)

                _rawDirectory.update { shown ->
                    if (shown.path == target) RawDirectoryListing(target, enrichedEntries) else shown
                }
            } catch (error: CancellationException) {
                throw error
            } finally {
                countEnrichmentJobs.remove(targetKey)
            }
        }
    }

    private fun hasUnknownCounts(entry: RawDirectoryEntry): Boolean {
        return entry.directAudioCount == UNKNOWN_AUDIO_COUNT || entry.totalAudioCount == UNKNOWN_AUDIO_COUNT
    }

    private suspend fun getOrBuildMediaStoreDirectoryIndex(forceRefresh: Boolean): MediaStoreDirectoryIndex {
        if (!forceRefresh) {
            mediaStoreDirectoryIndex?.let { return it }
        }

        return mediaStoreIndexMutex.withLock {
            if (!forceRefresh) {
                mediaStoreDirectoryIndex?.let { return@withLock it }
            }

            val index = buildMediaStoreDirectoryIndex()
            mediaStoreDirectoryIndex = index
            index
        }
    }

    private suspend fun buildMediaStoreDirectoryIndex(): MediaStoreDirectoryIndex = withContext(Dispatchers.IO) {
        val childrenByParent = mutableMapOf<String, MutableSet<String>>()
        val directAudioCountByPath = mutableMapOf<String, Int>()
        val totalAudioCountByPath = mutableMapOf<String, Int>()
        val indexedRoots = StorageUtils.getAvailableStorages(context).map { normalizePath(it.path) }
        val storageRoots = indexedRoots.sortedByDescending { it.length }

        if (storageRoots.isEmpty()) {
            return@withContext MediaStoreDirectoryIndex(
                storageRoots = indexedRoots,
                childrenByParent = emptyMap(),
                directAudioCountByPath = emptyMap(),
                totalAudioCountByPath = emptyMap()
            )
        }

        val minDurationMs = userPreferencesRepository.minSongDurationFlow.first()
        val (selection, selectionArgs) = buildLocalAudioSelection(minDurationMs)
        val projection = arrayOf(MediaStore.Audio.Media.DATA)

        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            null
        )?.use { cursor ->
            val dataIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            while (cursor.moveToNext()) {
                val songPath = cursor.getString(dataIndex) ?: continue
                val parentFile = File(songPath).parentFile ?: continue
                val parentPath = normalizePath(parentFile)
                val storageRoot = storageRoots.firstOrNull { parentPath == it || parentPath.startsWith("$it/") } ?: continue

                if (parentPath.contains("/.")) continue

                directAudioCountByPath[parentPath] = (directAudioCountByPath[parentPath] ?: 0) + 1

                var currentPath = parentPath
                while (true) {
                    totalAudioCountByPath[currentPath] = (totalAudioCountByPath[currentPath] ?: 0) + 1
                    if (currentPath == storageRoot) break

                    val parentOfCurrent = File(currentPath).parentFile?.let(::normalizePath) ?: break
                    if (parentOfCurrent != storageRoot && !currentPath.startsWith("$storageRoot/")) break

                    childrenByParent.getOrPut(parentOfCurrent) { linkedSetOf() }.add(currentPath)
                    currentPath = parentOfCurrent
                }
            }
        }

        MediaStoreDirectoryIndex(
            storageRoots = indexedRoots,
            childrenByParent = childrenByParent.mapValues { it.value.toSet() },
            directAudioCountByPath = directAudioCountByPath.toMap(),
            totalAudioCountByPath = totalAudioCountByPath.toMap()
        )
    }

    private fun prefetchChildDirectories(entries: List<RawDirectoryEntry>) {
        entries.asSequence()
            .take(PREFETCH_CHILDREN_LIMIT)
            .forEach { entry ->
                val targetKey = entry.canonicalPath
                if (directoryChildrenCache.containsKey(targetKey)) return@forEach
                if (!prefetchedDirectoryKeys.add(targetKey)) return@forEach

                scope.launch(prefetchDispatcher) {
                    try {
                        val index = getOrBuildMediaStoreDirectoryIndex(forceRefresh = false)
                        val prefetchedEntries = listImmediateDirectoryEntries(entry.file, index)
                        directoryChildrenCache[targetKey] = prefetchedEntries
                        enrichDirectoryEntries(
                            target = entry.file,
                            currentEntries = prefetchedEntries,
                            forceRefresh = false
                        )
                    } catch (error: CancellationException) {
                        prefetchedDirectoryKeys.remove(targetKey)
                        throw error
                    } catch (_: Throwable) {
                        prefetchedDirectoryKeys.remove(targetKey)
                    }
                }
            }
    }

    fun isAtRoot(): Boolean = _currentPath.value.path == visibleRoot.path

    fun rootDirectory(): File = visibleRoot

    private fun normalizePath(file: File): String = file.absolutePath
    private fun normalizePath(path: String): String = File(path).absolutePath
}
