package com.lostf1sh.pixelplayeross.data

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.lostf1sh.pixelplayeross.data.repository.LyricsData
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository.PlaybackEvent
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier

/**
 * Files this app saves with Gson must keep loading across releases. Release builds used to write
 * these classes under R8's short names (`a`, `b`… in declaration order, as the release mapping
 * shows), debug builds under the field names.
 */
class SavedJsonKeysTest {

    private val gson = Gson()

    @Test
    fun `playback history written under short keys loads and is saved under full keys`() {
        val event = gson.fromJson(
            """{"a":"41","b":9000,"c":4000,"d":5000,"e":9000}""",
            PlaybackEvent::class.java
        )

        assertEquals(PlaybackEvent("41", 9000, 4000, 5000, 9000), event)
        assertEquals(
            """{"songId":"41","timestamp":9000,"durationMs":4000,"startTimestamp":5000,"endTimestamp":9000}""",
            gson.toJson(event)
        )
        assertEquals(event, gson.fromJson(gson.toJson(event), PlaybackEvent::class.java))
    }

    @Test
    fun `engagement stats load from short and full keys`() {
        val expected = DailyMixManager.SongEngagementStats(3, 4000, 5000)

        listOf(
            """{"a":3,"b":4000,"c":5000}""",
            """{"playCount":3,"totalPlayDurationMs":4000,"lastPlayedTimestamp":5000}"""
        ).forEach {
            assertEquals(expected, gson.fromJson(it, DailyMixManager.SongEngagementStats::class.java))
        }
    }

    @Test
    fun `cached lyrics load from short and full keys`() {
        val expected = LyricsData("plain", "synced", "words")

        listOf(
            """{"a":"plain","b":"synced","c":"words"}""",
            """{"plainLyrics":"plain","syncedLyrics":"synced","wordByWordLyrics":"words"}"""
        ).forEach { assertEquals(expected, gson.fromJson(it, LyricsData::class.java)) }
    }

    // Without an explicit name R8 renames the key again, which no test on the JVM would show.
    @Test
    fun `every saved field names its key explicitly`() {
        val classes = listOf(
            PlaybackEvent::class.java,
            DailyMixManager.SongEngagementStats::class.java,
            LyricsData::class.java
        )

        val unnamed = classes.flatMap { type ->
            type.declaredFields
                .filter { !Modifier.isStatic(it.modifiers) }
                .filter { it.getAnnotation(SerializedName::class.java)?.value != it.name }
                .map { "${type.simpleName}.${it.name}" }
        }

        assertEquals(emptyList<String>(), unnamed)
    }
}
