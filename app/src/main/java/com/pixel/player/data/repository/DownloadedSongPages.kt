package com.pixel.player.data.repository

import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.model.StorageFilter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/**
 * Pages of a library list. The sources follow the songs themselves; a list of downloaded songs is
 * also loaded again, around the visible rows, when a download is finished or removed.
 */
internal fun <K : Any, V : Any> libraryPages(
    config: PagingConfig,
    storageFilter: StorageFilter,
    musicDao: MusicDao,
    source: () -> PagingSource<K, V>
): Flow<PagingData<V>> {
    if (storageFilter != StorageFilter.DOWNLOADED) return Pager(config, pagingSourceFactory = source).flow
    return channelFlow {
        val sources = InvalidatingPagingSourceFactory(source)
        launch { musicDao.observeFinishedDownloads().distinctUntilChanged().drop(1).collect { sources.invalidate() } }
        Pager(config, pagingSourceFactory = sources).flow.collect { send(it) }
    }
}
