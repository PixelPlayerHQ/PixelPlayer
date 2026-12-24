package com.pixel.player.data.backup.module

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.database.SearchHistoryDao
import com.pixel.player.data.database.SearchHistoryEntity
import com.pixel.player.di.BackupGson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Reader
import java.io.Writer
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SearchHistoryModuleHandler @Inject constructor(
    private val searchHistoryDao: SearchHistoryDao,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.SEARCH_HISTORY

    override suspend fun export(out: Writer) = withContext(Dispatchers.IO) {
        gson.toJson(searchHistoryDao.getAll(), out)
    }

    override suspend fun snapshot(out: Writer) = export(out)

    override suspend fun restore(
        payload: Reader,
        songMetadata: Map<String, BackupSongMetadata>
    ) = withContext(Dispatchers.IO) {
        val type = TypeToken.getParameterized(List::class.java, SearchHistoryEntity::class.java).type
        val history: List<SearchHistoryEntity> = gson.fromJson(payload, type)
        searchHistoryDao.replaceAll(history)
    }

    override suspend fun rollback(snapshot: Reader) = restore(snapshot)
}
