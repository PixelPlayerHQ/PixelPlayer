package com.lostf1sh.pixelplayeross.data.database

import androidx.paging.PagingSource
import androidx.paging.PagingState
import androidx.room.InvalidationTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

internal sealed interface SongPageKey {
    data class Offset(val position: Int) : SongPageKey
    data class After(val sortValue: Any, val songId: Long, val offset: Int) : SongPageKey
    data class Before(val sortValue: Any, val songId: Long, val offset: Int) : SongPageKey
}

/**
 * Hybrid Keyset + Jump-Offset [PagingSource] for primary indexed song sorts.
 *
 * - Sequential downward (`Append`) and upward (`Prepend`) scrolling executes pure O(log N)
 *   SQLite row-value B-tree seeks `(col, id) > (?, ?)` / `< (?, ?)` with **zero `OFFSET` scan**,
 *   keeping frame-budget DB time constant even at row 50,000.
 * - Initial refresh and scrollbar/locate-track jumps use exact `itemsBefore` / `itemsAfter`
 *   placeholder counts so fast-scroll and `scrollToItem(index)` continue working identically.
 * - Subscribes to Room's `InvalidationTracker` on `"songs"` so mutations invalidate immediately.
 */
internal class SongKeysetPagingSource(
    private val database: PixelPlayerDatabase?,
    private val musicDao: MusicDao,
    private val spec: LibraryQueryBuilder.KeysetSortSpec,
    private val allowedParentDirs: List<String>,
    private val applyDirectoryFilter: Boolean,
    private val filterMode: Int
) : PagingSource<SongPageKey, SongEntity>() {

    override val jumpingSupported: Boolean = true

    private val observerRegistered = AtomicBoolean(false)
    @Volatile
    private var cachedTotalCount: Int = -1

    private val invalidationObserver = object : InvalidationTracker.Observer(arrayOf("songs")) {
        override fun onInvalidated(tables: Set<String>) {
            invalidate()
        }
    }

    init {
        registerInvalidatedCallback {
            if (observerRegistered.get()) {
                database?.invalidationTracker?.removeObserver(invalidationObserver)
            }
        }
    }

    private fun ensureObserverRegistered() {
        if (database != null && observerRegistered.compareAndSet(false, true)) {
            database.invalidationTracker.addObserver(invalidationObserver)
        }
    }

    override fun getRefreshKey(state: PagingState<SongPageKey, SongEntity>): SongPageKey? {
        val anchor = state.anchorPosition ?: return null
        val targetOffset = (anchor - state.config.initialLoadSize / 2).coerceAtLeast(0)
        return SongPageKey.Offset(targetOffset)
    }

    override suspend fun load(params: LoadParams<SongPageKey>): LoadResult<SongPageKey, SongEntity> {
        return try {
            withContext(Dispatchers.IO) {
                ensureObserverRegistered()
                if (invalid) return@withContext LoadResult.Invalid()

                val totalCount = getOrLoadTotalCount()
                if (totalCount == 0) {
                    return@withContext LoadResult.Page(
                        data = emptyList(),
                        prevKey = null,
                        nextKey = null,
                        itemsBefore = 0,
                        itemsAfter = 0
                    )
                }

                when (val key = params.key) {
                    null, is SongPageKey.Offset -> {
                        val startPos = (key?.position ?: 0)
                            .coerceIn(0, (totalCount - 1).coerceAtLeast(0))
                        val limit = params.loadSize.coerceAtLeast(1)
                        val query = LibraryQueryBuilder.buildSongsQuery(
                            allowedParentDirs = allowedParentDirs,
                            applyDirectoryFilter = applyDirectoryFilter,
                            sortOrder = spec.sortKey,
                            filterMode = filterMode,
                            secondarySortOrder = null,
                            limit = limit,
                            offset = startPos
                        )
                        val items = musicDao.getSongsPageRaw(query)
                        if (invalid) return@withContext LoadResult.Invalid()
                        val itemsAfter = (totalCount - startPos - items.size).coerceAtLeast(0)
                        buildPage(items = items, itemsBefore = startPos, itemsAfter = itemsAfter)
                    }

                    is SongPageKey.After -> {
                        val limit = params.loadSize.coerceAtLeast(1)
                        val query = LibraryQueryBuilder.buildSongsKeysetPageQuery(
                            spec = spec,
                            allowedParentDirs = allowedParentDirs,
                            applyDirectoryFilter = applyDirectoryFilter,
                            filterMode = filterMode,
                            anchorSortValue = key.sortValue,
                            anchorSongId = key.songId,
                            forward = true,
                            limit = limit
                        )
                        val items = musicDao.getSongsPageRaw(query)
                        if (invalid) return@withContext LoadResult.Invalid()
                        val itemsBefore = key.offset.coerceIn(0, totalCount)
                        val itemsAfter = if (items.size < limit) {
                            0
                        } else {
                            (totalCount - itemsBefore - items.size).coerceAtLeast(0)
                        }
                        buildPage(items = items, itemsBefore = itemsBefore, itemsAfter = itemsAfter)
                    }

                    is SongPageKey.Before -> {
                        val availableBefore = key.offset.coerceAtLeast(0)
                        val limit = minOf(params.loadSize.coerceAtLeast(1), availableBefore)
                        if (limit <= 0) {
                            return@withContext LoadResult.Page(
                                data = emptyList(),
                                prevKey = null,
                                nextKey = null,
                                itemsBefore = 0,
                                itemsAfter = totalCount
                            )
                        }
                        val query = LibraryQueryBuilder.buildSongsKeysetPageQuery(
                            spec = spec,
                            allowedParentDirs = allowedParentDirs,
                            applyDirectoryFilter = applyDirectoryFilter,
                            filterMode = filterMode,
                            anchorSortValue = key.sortValue,
                            anchorSongId = key.songId,
                            forward = false,
                            limit = limit
                        )
                        val reversedItems = musicDao.getSongsPageRaw(query)
                        if (invalid) return@withContext LoadResult.Invalid()
                        val items = reversedItems.asReversed()
                        val itemsBefore = if (items.size < limit) {
                            0
                        } else {
                            (availableBefore - items.size).coerceAtLeast(0)
                        }
                        val itemsAfter = (totalCount - itemsBefore - items.size).coerceAtLeast(0)
                        buildPage(items = items, itemsBefore = itemsBefore, itemsAfter = itemsAfter)
                    }
                }
            }
        } catch (e: Exception) {
            LoadResult.Error(e)
        }
    }

    private suspend fun getOrLoadTotalCount(): Int {
        val cached = cachedTotalCount
        if (cached >= 0) return cached
        val countQuery = LibraryQueryBuilder.buildSongsCountQuery(
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter,
            filterMode = filterMode
        )
        return musicDao.countSongsRaw(countQuery).also { cachedTotalCount = it }
    }

    private fun buildPage(
        items: List<SongEntity>,
        itemsBefore: Int,
        itemsAfter: Int
    ): LoadResult.Page<SongPageKey, SongEntity> {
        val prevKey = if (itemsBefore > 0 && items.isNotEmpty()) {
            val first = items.first()
            SongPageKey.Before(
                sortValue = spec.extractValue(first),
                songId = first.id,
                offset = itemsBefore
            )
        } else {
            null
        }
        val nextKey = if (itemsAfter > 0 && items.isNotEmpty()) {
            val last = items.last()
            SongPageKey.After(
                sortValue = spec.extractValue(last),
                songId = last.id,
                offset = itemsBefore + items.size
            )
        } else {
            null
        }
        return LoadResult.Page(
            data = items,
            prevKey = prevKey,
            nextKey = nextKey,
            itemsBefore = itemsBefore,
            itemsAfter = itemsAfter
        )
    }
}
