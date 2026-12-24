package com.pixel.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.PlaybackQueueSnapshot
import java.nio.file.Path
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class PlaybackQueueSnapshotStoreTest {

    @TempDir
    lateinit var dir: Path

    private val json = Json { ignoreUnknownKeys = true }
    private val queueFile get() = dir.resolve("playback_queue_snapshot.json").toFile()
    private val stateFile get() = dir.resolve("playback_queue_state.json").toFile()
    private var dataStore: DataStore<Preferences>? = null

    private fun TestScope.dataStore(): DataStore<Preferences> = dataStore
        ?: PreferenceDataStoreFactory.create(scope = backgroundScope) {
            dir.resolve("settings.preferences_pb").toFile()
        }.also { dataStore = it }

    /** A store as a new process opens it. */
    private fun TestScope.openStore() = PlaybackQueueSnapshotStore(queueFile, json, dataStore())

    private fun item(id: String, originalPosition: Int? = null) =
        PlaybackQueueItemSnapshot(mediaId = id, uri = "content://media/$id", originalPosition = originalPosition)

    /** What a restart brings back; when and under which name it was saved does not matter. */
    private fun PlaybackQueueSnapshot?.content() = this?.copy(savedAtEpochMs = 0L, queueId = null)

    @Test
    fun `a queue saved by an older version loads as it was`() = runTest {
        queueFile.writeText(OLD_SNAPSHOT)

        val snapshot = checkNotNull(openStore().load())

        assertEquals(listOf("11", "12"), snapshot.items.map { it.mediaId })
        assertEquals("playlist-1", snapshot.items[1].playlistId)
        assertEquals(listOf(null, null), snapshot.items.map { it.originalPosition })
        assertEquals("12", snapshot.currentMediaId)
        assertEquals(1, snapshot.currentIndex)
        assertEquals(61_500L, snapshot.currentPositionMs)
        assertEquals(2, snapshot.repeatMode)
        assertTrue(snapshot.shuffleEnabled)
        assertTrue(snapshot.playWhenReady)
    }

    @Test
    fun `a position saved after an update from an older version survives a restart`() = runTest {
        queueFile.writeText(OLD_SNAPSHOT)
        val store = openStore()
        val old = checkNotNull(store.load())

        store.save(old.copy(currentPositionMs = 90_000L))

        assertEquals(old.copy(currentPositionMs = 90_000L).content(), openStore().load().content())
    }

    @Test
    fun `a queue the first versions kept in the settings moves to its file`() = runTest {
        val key = stringPreferencesKey("playback_queue_snapshot_v1")
        dataStore().edit { it[key] = OLD_SNAPSHOT }

        assertEquals(listOf("11", "12"), openStore().load()?.items?.map { it.mediaId })

        assertNull(dataStore().data.first()[key])
        assertEquals(listOf("11", "12"), openStore().load()?.items?.map { it.mediaId })
    }

    @Test
    fun `a restart brings back position, order, shuffle and repeat`() = runTest {
        val snapshot = PlaybackQueueSnapshot(
            items = listOf(item("c", 2), item("a", 0), item("added"), item("b", 1)),
            currentMediaId = "a",
            currentIndex = 1,
            currentPositionMs = 1_000L,
            repeatMode = 1,
            shuffleEnabled = true
        )
        val later = snapshot.copy(
            currentMediaId = "b",
            currentIndex = 3,
            currentPositionMs = 3_600_000L,
            playWhenReady = true,
            repeatMode = 2
        )
        val store = openStore()

        store.save(snapshot)
        assertEquals(snapshot.content(), openStore().load().content())

        store.save(later)
        assertEquals(later.content(), openStore().load().content())
    }

    @Test
    fun `saving the position of a long queue leaves the file with its songs alone`() = runTest {
        val items = List(5_000) { item("$it") }
        val snapshot = PlaybackQueueSnapshot(items = items, currentMediaId = "0")
        val store = openStore()
        store.save(snapshot)
        assertTrue(queueFile.delete())

        // The service builds the list anew after every queue event, so it is equal, not the same.
        store.save(snapshot.copy(items = items.map { it.copy() }, currentPositionMs = 30_000L))
        store.save(snapshot.copy(currentPositionMs = 60_000L))

        assertFalse(queueFile.exists())
        assertTrue(stateFile.length() in 1L..1_000L)
    }

    @Test
    fun `a position belongs only to the queue it was saved for`() = runTest {
        val store = openStore()
        val first = PlaybackQueueSnapshot(items = listOf(item("a"), item("b")), currentMediaId = "a")
        store.save(first)
        store.save(first.copy(currentMediaId = "b", currentIndex = 1, currentPositionMs = 50_000L))
        val stateOfFirst = stateFile.readText()

        val second = PlaybackQueueSnapshot(items = listOf(item("b"), item("c")), currentMediaId = "b")
        store.save(second)
        // As after a crash between writing the new queue and removing the old state.
        stateFile.writeText(stateOfFirst)

        assertEquals(second.content(), openStore().load().content())
    }

    @Test
    fun `a damaged state file costs only the last position`() = runTest {
        val snapshot = PlaybackQueueSnapshot(items = listOf(item("a")), currentMediaId = "a", currentPositionMs = 5L)
        val store = openStore()
        store.save(snapshot)
        store.save(snapshot.copy(currentPositionMs = 9L))
        stateFile.writeText("")

        assertEquals(snapshot.content(), openStore().load().content())
    }

    @Test
    fun `an update changes the saved queue and null forgets it`() = runTest {
        val store = openStore()
        store.update { error("Nothing is saved yet") }
        store.save(PlaybackQueueSnapshot(items = listOf(item("a"), item("b")), currentMediaId = "a"))

        store.update { saved -> saved.copy(items = saved.items.take(1)) }
        assertEquals(listOf("a"), openStore().load()?.items?.map { it.mediaId })

        store.update { null }
        assertNull(openStore().load())
    }

    private companion object {
        const val OLD_SNAPSHOT = """{"items":[{"mediaId":"11","uri":"content://media/11","title":"One",""" +
            """"artist":"Artist","albumTitle":"Album","durationMs":180000},{"mediaId":"12",""" +
            """"uri":"navidrome://12","title":"Two","playlistId":"playlist-1"}],"currentMediaId":"12",""" +
            """"currentIndex":1,"currentPositionMs":61500,"playWhenReady":true,"repeatMode":2,""" +
            """"shuffleEnabled":true,"savedAtEpochMs":1750000000000}"""
    }
}
