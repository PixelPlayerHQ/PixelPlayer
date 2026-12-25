package com.pixel.player.data.backup.format

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class JsonEntryCounterTest {

    private fun count(json: String, chunkSize: Int = json.length.coerceAtLeast(1)): Int {
        val counter = JsonEntryCounter()
        json.toByteArray().toList().chunked(chunkSize).forEach { chunk ->
            counter.accept(chunk.toByteArray(), 0, chunk.size)
        }
        return counter.count
    }

    @Test
    fun `only the entries of the outer array count`() {
        val json = """[{"a":[1,2,3],"b":"x],[\"y,"},{"a":[],"b":"\\"},"text, too"]"""

        assertEquals(3, count(json))
        assertEquals(3, count(json, chunkSize = 1))
    }

    @Test
    fun `an object counts its first list and a document without one is one entry`() {
        assertEquals(0, count("[ ]"))
        assertEquals(1, count("[[]]"))
        assertEquals(3, count("""{"playlists":[{"songIds":["1","2"]},{},{}],"modes":{"a":"b","c":"d"},"more":[1,2,3,4]}"""))
        assertEquals(0, count("""{"playlists":[],"modes":{"a":"b","c":"d"},"sort":"name"}"""))
        assertEquals(1, count("""{"7":{"title":"One","artists":["A","B"]}}"""))
    }
}
