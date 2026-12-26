package com.pixel.player.data.network.navidrome

import com.google.common.truth.Truth.assertThat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test

class NavidromeResponseParserTest {

    private fun song(created: String?) = JSONObject().apply {
        put("id", "song-1")
        put("title", "Track")
        put("artist", "Artist")
        put("album", "Album")
        put("duration", 180)
        if (created != null) put("created", created)
    }

    @Test
    fun `song created timestamp is parsed to epoch millis`() {
        val parsed = NavidromeResponseParser.parseSong(song("2024-03-15T10:20:30.123Z"))

        assertThat(parsed.created).isEqualTo(1_710_498_030_123L)
    }

    @Test
    fun `song created timestamp with nanosecond precision is parsed`() {
        val parsed = NavidromeResponseParser.parseSong(song("2024-03-15T10:20:30.123456789Z"))

        assertThat(parsed.created).isEqualTo(1_710_498_030_123L)
    }

    @Test
    fun `song without created timestamp reports zero`() {
        assertThat(NavidromeResponseParser.parseSong(song(null)).created).isEqualTo(0L)
        assertThat(NavidromeResponseParser.parseSong(song("not-a-date")).created).isEqualTo(0L)
    }

    @Test
    fun `song disc and track numbers are parsed`() {
        val parsed = NavidromeResponseParser.parseSong(
            song(null).apply {
                put("track", 1)
                put("discNumber", 2)
            }
        )

        assertThat(parsed.discNumber).isEqualTo(2)
        assertThat(parsed.trackNumber).isEqualTo(1)
    }

    @Test
    fun `only the explicit status marks a song as explicit`() {
        fun isExplicit(status: String?) =
            NavidromeResponseParser.parseSong(song(null).apply { put("explicitStatus", status) }).isExplicit

        assertThat(isExplicit("explicit")).isTrue()
        assertThat(isExplicit("clean")).isFalse()
        assertThat(isExplicit("")).isFalse()
        assertThat(isExplicit(null)).isFalse()
    }

    @Test
    fun `OpenSubsonic genres lists win over the single legacy genre`() {
        val json = song(null).apply {
            put("genre", "House")
            put(
                "genres",
                JSONArray(listOf(JSONObject().put("name", "House"), JSONObject().put("name", "Electronic")))
            )
        }

        assertThat(NavidromeResponseParser.parseSong(json).genre).isEqualTo("House; Electronic")
        assertThat(NavidromeResponseParser.parseAlbum(json).genre).isEqualTo("House; Electronic")
    }

    @Test
    fun `servers without a genres list fall back to the legacy genre`() {
        val legacy = song(null).put("genre", "Jazz")
        val emptyList = song(null).put("genre", "Jazz").put("genres", JSONArray())

        assertThat(NavidromeResponseParser.parseSong(legacy).genre).isEqualTo("Jazz")
        assertThat(NavidromeResponseParser.parseSong(emptyList).genre).isEqualTo("Jazz")
        assertThat(NavidromeResponseParser.parseSong(song(null)).genre).isNull()
    }

    @Test
    fun `OpenSubsonic song annotations and metadata are parsed`() {
        val json = song("2024-03-15T10:20:30Z").apply {
            put("starred", "2024-04-01T00:00:00Z")
            put("userRating", 4)
            put("playCount", 7)
            put("played", "2024-05-01T12:00:00Z")
            put("bitRate", 1411)
            put("suffix", "flac")
            put("size", 31_000_000L)
            put("coverArt", "mf-1_abc")
            put("albumId", "al-1")
            put("musicBrainzId", "mbid-1")
            put("replayGain", JSONObject().put("trackGain", -6.5).put("albumPeak", 0.98))
            put("artists", JSONArray().put(JSONObject().put("id", "ar-1").put("name", "A")).put(JSONObject().put("id", "ar-2").put("name", "B")))
            put("albumArtists", JSONArray().put(JSONObject().put("id", "ar-1").put("name", "A")))
            put("genres", JSONArray().put(JSONObject().put("name", "Rock")))
        }

        val parsed = NavidromeResponseParser.parseSong(json)

        assertThat(parsed.starred).isEqualTo(1_711_929_600_000L)
        assertThat(parsed.userRating).isEqualTo(4)
        assertThat(parsed.playCount).isEqualTo(7)
        assertThat(parsed.played).isEqualTo(1_714_564_800_000L)
        assertThat(parsed.bitRate).isEqualTo(1411)
        assertThat(parsed.suffix).isEqualTo("flac")
        assertThat(parsed.size).isEqualTo(31_000_000L)
        assertThat(parsed.coverArt).isEqualTo("mf-1_abc")
        assertThat(parsed.albumId).isEqualTo("al-1")
        assertThat(parsed.musicBrainzId).isEqualTo("mbid-1")
        assertThat(parsed.replayGain?.trackGain).isEqualTo(-6.5f)
        assertThat(parsed.replayGain?.albumPeak).isEqualTo(0.98f)
        assertThat(parsed.replayGain?.albumGain).isNull()
        assertThat(parsed.artists.map { it.id to it.name }).containsExactly("ar-1" to "A", "ar-2" to "B").inOrder()
        assertThat(parsed.albumArtists.map { it.name }).containsExactly("A")
        assertThat(parsed.genres).containsExactly("Rock")
    }

    @Test
    fun `songs without annotations are unstarred and unrated`() {
        val parsed = NavidromeResponseParser.parseSong(song(null))

        assertThat(parsed.starred).isNull()
        assertThat(parsed.userRating).isEqualTo(0)
        assertThat(parsed.played).isEqualTo(0L)
        assertThat(parsed.replayGain).isNull()
        assertThat(parsed.artists).isEmpty()
    }

    @Test
    fun `album starred and created are parsed`() {
        val album = NavidromeResponseParser.parseAlbum(
            JSONObject().put("id", "al-1").put("name", "Album").put("coverArt", "al-1_0")
                .put("starred", "2024-04-01T00:00:00Z").put("created", "2024-03-15T10:20:30Z")
        )

        assertThat(album.coverArt).isEqualTo("al-1_0")
        assertThat(album.starred).isEqualTo(1_711_929_600_000L)
        assertThat(album.created).isEqualTo(1_710_498_030_000L)
    }

    @Test
    fun `every structured lyrics entry is kept with timing and offset`() {
        val response = JSONObject().put(
            "lyricsList",
            JSONObject().put(
                "structuredLyrics",
                JSONArray()
                    .put(
                        JSONObject().put("lang", "xxx").put("synced", false)
                            .put("line", JSONArray().put(JSONObject().put("value", "plain one")).put(JSONObject().put("value", "plain two")))
                    )
                    .put(
                        JSONObject().put("lang", "eng").put("synced", true).put("offset", -100)
                            .put("displayTitle", "Hysteria")
                            .put(
                                "line",
                                JSONArray()
                                    .put(JSONObject().put("start", 0).put("value", "It's bugging me"))
                                    .put(JSONObject().put("start", 2000).put("value", "Grating me"))
                            )
                    )
                    .put(
                        JSONObject().put("kind", "translation").put("lang", "deu").put("synced", true)
                            .put("line", JSONArray().put(JSONObject().put("start", 0).put("value", "Es nervt mich")))
                    )
            )
        )

        val entries = NavidromeResponseParser.parseLyricsList(response)

        assertThat(entries).hasSize(3)
        val unsynced = entries[0]
        assertThat(unsynced.synced).isFalse()
        assertThat(unsynced.isLanguageKnown).isFalse()
        assertThat(unsynced.lines.map { it.startMs }).containsExactly(null, null)
        assertThat(unsynced.text).isEqualTo("plain one\nplain two")
        val synced = entries[1]
        assertThat(synced.offsetMs).isEqualTo(-100L)
        assertThat(synced.displayTitle).isEqualTo("Hysteria")
        assertThat(synced.lines.map { it.startMs }).containsExactly(0L, 2000L).inOrder()
        assertThat(synced.displayTimeMs(2000L)).isEqualTo(2100L)
        assertThat(entries[2].isMain).isFalse()
        assertThat(entries.preferredLyrics()).isSameInstanceAs(synced)
    }

    @Test
    fun `enhanced lyrics keep line ends, agents and word cues`() {
        val entry = NavidromeResponseParser.parseStructuredLyrics(
            JSONObject().put("kind", "main").put("lang", "eng").put("synced", true)
                .put("line", JSONArray().put(JSONObject().put("start", 1000).put("end", 4000).put("value", "You and I")))
                .put("agents", JSONArray().put(JSONObject().put("id", "lead").put("role", "main").put("name", "Singer")))
                .put(
                    "cueLine",
                    JSONArray().put(
                        JSONObject().put("index", 0).put("agentId", "lead").put("start", 1000).put("end", 4000)
                            .put("value", "You and I")
                            .put(
                                "cue",
                                JSONArray()
                                    .put(JSONObject().put("start", 1000).put("end", 1800).put("value", "You ").put("byteStart", 0).put("byteEnd", 3))
                                    .put(JSONObject().put("start", 2400).put("value", "I").put("byteStart", 8).put("byteEnd", 8))
                            )
                    )
                )
        )

        assertThat(entry.lines.single().endMs).isEqualTo(4000L)
        assertThat(entry.agents.single().name).isEqualTo("Singer")
        val cueLine = entry.cueLines.single()
        assertThat(cueLine.agentId).isEqualTo("lead")
        assertThat(cueLine.cues.map { it.value }).containsExactly("You ", "I").inOrder()
        assertThat(cueLine.cues[1].endMs).isNull()
        assertThat(cueLine.cues[0].byteEnd).isEqualTo(3)
    }

    @Test
    fun `starred2 and play queue responses are parsed`() {
        val starred = NavidromeResponseParser.parseStarred2(
            JSONObject().put(
                "starred2",
                JSONObject()
                    .put("song", JSONArray().put(song(null).put("starred", "2024-04-01T00:00:00Z")))
                    .put("album", JSONArray().put(JSONObject().put("id", "al-1").put("name", "Album")))
            )
        )
        val queue = NavidromeResponseParser.parsePlayQueue(
            JSONObject().put(
                "playQueue",
                JSONObject().put("current", "song-1").put("position", 1500).put("changed", "0001-01-01T00:00:00Z")
                    .put("entry", JSONArray().put(song(null)))
            ),
            "playQueue"
        )

        assertThat(starred.songs.single().starred).isEqualTo(1_711_929_600_000L)
        assertThat(starred.albums.single().id).isEqualTo("al-1")
        assertThat(starred.artists).isEmpty()
        assertThat(queue?.currentId).isEqualTo("song-1")
        assertThat(queue?.positionMs).isEqualTo(1500L)
        assertThat(queue?.changed).isEqualTo(0L)
        assertThat(queue?.songs?.single()?.id).isEqualTo("song-1")
    }

    @Test
    fun `readonly and smart playlists are parsed as read-only`() {
        fun playlist(fill: JSONObject.() -> Unit) =
            NavidromeResponseParser.parsePlaylist(JSONObject().put("id", "p").put("name", "P").apply(fill))

        assertThat(playlist { put("readonly", true) }.readOnly).isTrue()
        assertThat(playlist { put("validUntil", "2026-12-21T10:00:00Z") }.readOnly).isTrue()
        assertThat(playlist { put("validUntil", JSONObject.NULL) }.readOnly).isFalse()
        assertThat(playlist { put("owner", "alice") }.readOnly).isFalse()
    }

    @Test
    fun `explicit JSON null currentIndex in play queue parses as null rather than zero`() {
        val queue = NavidromeResponseParser.parsePlayQueue(
            JSONObject().put(
                "playQueueByIndex",
                JSONObject()
                    .put("currentIndex", JSONObject.NULL)
                    .put("position", 500)
                    .put("entry", JSONArray().put(song(null)))
            ),
            "playQueueByIndex"
        )

        assertThat(queue?.currentIndex).isNull()
    }
}
