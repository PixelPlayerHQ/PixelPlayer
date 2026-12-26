package com.pixel.player.video

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

@Immutable
data class VideoList(val id: String, val name: String, val videoIds: List<Long>)

/** The person's own lists of videos. */
internal class VideoLists private constructor(context: Context) {
    private val preferences = context.getSharedPreferences("video_lists", Context.MODE_PRIVATE)
    private val _lists = MutableStateFlow(read())
    val lists: StateFlow<List<VideoList>> = _lists.asStateFlow()

    fun create(name: String, videoIds: List<Long> = emptyList()) =
        store(_lists.value + VideoList(UUID.randomUUID().toString(), name.trim(), videoIds))

    fun rename(id: String, name: String) = change(id) { it.copy(name = name.trim()) }

    fun delete(id: String) = store(_lists.value.filterNot { it.id == id })

    fun add(id: String, videoId: Long) = change(id) { list ->
        if (videoId in list.videoIds) list else list.copy(videoIds = list.videoIds + videoId)
    }

    fun remove(id: String, videoId: Long) = change(id) { it.copy(videoIds = it.videoIds - videoId) }

    private fun change(id: String, transform: (VideoList) -> VideoList) =
        store(_lists.value.map { if (it.id == id) transform(it) else it })

    private fun store(lists: List<VideoList>) {
        _lists.value = lists
        val json = JSONArray()
        lists.forEach { list ->
            json.put(
                JSONObject()
                    .put("id", list.id)
                    .put("name", list.name)
                    .put("videos", JSONArray().apply { list.videoIds.forEach { put(it) } })
            )
        }
        preferences.edit { putString("lists", json.toString()) }
    }

    private fun read(): List<VideoList> = runCatching {
        val json = JSONArray(preferences.getString("lists", "[]"))
        List(json.length()) { index ->
            val item = json.getJSONObject(index)
            val videos = item.getJSONArray("videos")
            VideoList(item.getString("id"), item.getString("name"), List(videos.length()) { videos.getLong(it) })
        }
    }.getOrDefault(emptyList())

    companion object {
        @Volatile
        private var instance: VideoLists? = null

        fun get(context: Context): VideoLists = instance ?: synchronized(this) {
            instance ?: VideoLists(context.applicationContext).also { instance = it }
        }
    }
}
