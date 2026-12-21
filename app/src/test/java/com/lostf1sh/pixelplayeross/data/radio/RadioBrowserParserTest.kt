package com.lostf1sh.pixelplayeross.data.radio

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class RadioBrowserParserTest {

    @Test
    fun `stations prefer the resolved stream and keep what the player and lists need`() {
        val body = """
            [{
              "changeuuid": "c1",
              "stationuuid": "960e57c5-0601-11e8-ae97-52543be04c81",
              "name": "  SomaFM Groove Salad ",
              "url": "http://somafm.com/groovesalad.pls",
              "url_resolved": "https://ice1.somafm.com/groovesalad-128-mp3",
              "homepage": "https://somafm.com/",
              "favicon": "",
              "tags": "Ambient, chillout,ambient, , downtempo",
              "country": "The United States Of America",
              "countrycode": "us",
              "language": "english",
              "votes": 4321,
              "codec": "MP3",
              "bitrate": 128,
              "hls": 0,
              "lastcheckok": 1,
              "clickcount": 987,
              "clicktrend": -3,
              "geo_lat": null,
              "has_extended_info": false
            }]
        """.trimIndent()

        val station = RadioBrowserParser.stations(body).single()

        assertThat(station).isEqualTo(
            RadioStation(
                uuid = "960e57c5-0601-11e8-ae97-52543be04c81",
                name = "SomaFM Groove Salad",
                streamUrl = "https://ice1.somafm.com/groovesalad-128-mp3",
                homepage = "https://somafm.com/",
                favicon = null,
                tags = listOf("ambient", "chillout", "downtempo"),
                country = "The United States Of America",
                countryCode = "US",
                language = "english",
                codec = "MP3",
                bitrateKbps = 128,
                isHls = false,
                votes = 4321,
                clickCount = 987,
                clickTrend = -3,
            )
        )
    }

    @Test
    fun `unplayable, broken and duplicate stations are dropped`() {
        val body = """
            [
              {"stationuuid": "a", "name": "Fallback URL", "url": "http://a.example/stream", "url_resolved": ""},
              {"stationuuid": "a", "name": "Duplicate", "url": "http://a.example/other"},
              {"stationuuid": "", "name": "No id", "url": "http://b.example/stream"},
              {"stationuuid": "c", "name": "  ", "url": "http://c.example/stream"},
              {"stationuuid": "d", "name": "Not http", "url": "rtsp://d.example/stream"},
              {"stationuuid": "e", "name": "Broken", "url": "http://e.example/stream", "lastcheckok": 0}
            ]
        """.trimIndent()

        val stations = RadioBrowserParser.stations(body)

        assertThat(stations.map { it.uuid }).containsExactly("a")
        assertThat(stations.single().streamUrl).isEqualTo("http://a.example/stream")
    }

    @Test
    fun `private or loopback station URLs and traversal uuids are rejected`() {
        val body = """
            [
              {"stationuuid": "ok-1", "name": "Safe", "url_resolved": "https://radio.example.org/stream",
               "favicon": "http://127.0.0.1:8080/icon.png", "homepage": "http://192.168.1.1/"},
              {"stationuuid": "ssrf-1", "name": "Loopback", "url_resolved": "http://127.0.0.1:9000/secret"},
              {"stationuuid": "ssrf-2", "name": "Metadata", "url": "http://169.254.169.254/latest/meta-data"},
              {"stationuuid": "../vote/1", "name": "Traversal", "url": "https://radio.example.org/other"}
            ]
        """.trimIndent()

        val station = RadioBrowserParser.stations(body).single()
        assertThat(station.uuid).isEqualTo("ok-1")
        assertThat(station.favicon).isNull()
        assertThat(station.homepage).isNull()
        assertThat(RadioBrowserParser.clickUrl("""{"ok":true,"url":"http://127.0.0.1/internal"}""")).isNull()
    }

    @Test
    fun `hls comes from the flag or an m3u8 stream and numbers sent as text are read`() {
        val body = """
            [
              {"stationuuid": "flag", "name": "Flag", "url_resolved": "https://x.example/live", "hls": 1},
              {"stationuuid": "ext", "name": "Ext", "url_resolved": "https://y.example/master.M3U8?token=1", "hls": 0},
              {"stationuuid": "text", "name": "Text", "url": "https://z.example/aac", "bitrate": "96", "codec": "UNKNOWN"}
            ]
        """.trimIndent()

        val byId = RadioBrowserParser.stations(body).associateBy { it.uuid }

        assertThat(byId.getValue("flag").isHls).isTrue()
        assertThat(byId.getValue("ext").isHls).isTrue()
        assertThat(byId.getValue("text").isHls).isFalse()
        assertThat(byId.getValue("text").bitrateKbps).isEqualTo(96)
        assertThat(byId.getValue("text").codec).isNull()
    }

    @Test
    fun `countries keep one entry per code with its largest station count`() {
        val body = """
            [
              {"name": "Germany", "iso_3166_1": "DE", "stationcount": 3000},
              {"name": "germany", "iso_3166_1": "de", "stationcount": 12},
              {"name": "Nowhere", "iso_3166_1": "", "stationcount": 4},
              {"name": "Austria", "iso_3166_1": "AT", "stationcount": 400}
            ]
        """.trimIndent()

        val countries = RadioBrowserParser.countries(body)

        assertThat(countries).containsExactly(
            RadioCountry(code = "DE", name = "Germany", stationCount = 3000),
            RadioCountry(code = "AT", name = "Austria", stationCount = 400),
        )
    }

    @Test
    fun `genre chips keep known genres once each and drop places and foreign words`() {
        val tags = RadioBrowserParser.tags(
            """[{"name":"pop","stationcount":5000},{"name":"western-europe","stationcount":4000},
               {"name":"music","stationcount":3500},{"name":"Entretenimiento","stationcount":3000},
               {"name":" ","stationcount":3},{"name":"Hip Hop","stationcount":1200},
               {"name":"hiphop","stationcount":1100},{"name":"Jazz","stationcount":900}]"""
        )

        assertThat(tags).containsExactly(RadioTag("pop", 5000), RadioTag("hip hop", 1200), RadioTag("jazz", 900))
            .inOrder()
    }

    @Test
    fun `free-text tags read as words`() {
        assertThat(RadioGenres.displayName("western-europe", java.util.Locale.ENGLISH)).isEqualTo("Western Europe")
        assertThat(RadioGenres.displayName("easy listening", java.util.Locale.ENGLISH)).isEqualTo("Easy Listening")
    }

    @Test
    fun `click answer gives the stream only when the click counted`() {
        assertThat(RadioBrowserParser.clickUrl("""{"ok":true,"message":"retrieved station url","url":"https://s.example/live"}"""))
            .isEqualTo("https://s.example/live")
        assertThat(RadioBrowserParser.clickUrl("""{"ok":"false","message":"station not found","url":""}""")).isNull()
    }

    @Test
    fun `saved stations survive a round trip and older entries load with defaults`() {
        val station = RadioStation(uuid = "u", name = "N", streamUrl = "https://s", tags = listOf("jazz"), isHls = true)

        val decoded = RadioLibraryStore.decode(RadioLibraryStore.encode(listOf(station)))

        assertThat(decoded).containsExactly(station)
        assertThat(RadioLibraryStore.decode("""[{"uuid":"o","name":"Old","streamUrl":"http://o"}]"""))
            .containsExactly(RadioStation(uuid = "o", name = "Old", streamUrl = "http://o"))
    }

    @Test
    fun `playing a station moves it to the front of the recents without duplicates`() {
        val a = RadioStation(uuid = "a", name = "A", streamUrl = "https://a")
        val b = RadioStation(uuid = "b", name = "B", streamUrl = "https://b")
        val full = (1..RadioLibraryStore.MAX_RECENTS).map { RadioStation(uuid = "$it", name = "$it", streamUrl = "https://$it") }

        assertThat(RadioLibraryStore.withRecent(listOf(a, b), b).map { it.uuid }).containsExactly("b", "a").inOrder()
        val capped = RadioLibraryStore.withRecent(full, a)
        assertThat(capped).hasSize(RadioLibraryStore.MAX_RECENTS)
        assertThat(capped.first()).isEqualTo(a)
    }
}
