package com.pixel.player.data.youtube.playback

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.youtube.YouTubeAudioQuality
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeProblem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

/** The answers are shortened ones of the player endpoint from 2027-01-01. */
class YouTubeStreamTest {

    private val formats = listOf(
        format(139, "audio/mp4; codecs=\\\"mp4a.40.5\\\"", 48_813),
        format(140, "audio/mp4; codecs=\\\"mp4a.40.2\\\"", 129_502),
        format(249, "audio/webm; codecs=\\\"opus\\\"", 46_234),
        format(250, "audio/webm; codecs=\\\"opus\\\"", 61_149),
        format(251, "audio/webm; codecs=\\\"opus\\\"", 128_930),
        format(137, "video/mp4; codecs=\\\"avc1.640028\\\"", 4_000_000),
    )

    private fun format(itag: Int, mimeType: String, bitrate: Int, more: String = "", length: Int = 1_000) =
        """{"itag":$itag,"url":"https://rr1.googlevideo.com/videoplayback?itag=$itag","mimeType":"$mimeType",
            "averageBitrate":$bitrate,"contentLength":"$length"$more}"""

    private fun answer(formats: List<String>, more: String = ""): JsonObject = json(
        """{"playabilityStatus":{"status":"OK"},
            "streamingData":{"expiresInSeconds":"21540","adaptiveFormats":[${formats.joinToString(",")}]}$more}"""
    )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun itagFor(quality: YouTubeAudioQuality, formats: List<String> = this.formats, plays: (String) -> Boolean = { true }) =
        streamsIn(answer(formats), "TEST").bestFor(quality, plays)?.itag

    @Test
    fun `the quality decides between the formats the device plays`() {
        assertThat(itagFor(YouTubeAudioQuality.LOW)).isEqualTo(249)
        assertThat(itagFor(YouTubeAudioQuality.MEDIUM)).isEqualTo(250)
        assertThat(itagFor(YouTubeAudioQuality.HIGH)).isEqualTo(251)

        val withoutOpus = { codec: String -> codec != "opus" }
        assertThat(itagFor(YouTubeAudioQuality.LOW, plays = withoutOpus)).isEqualTo(139)
        assertThat(itagFor(YouTubeAudioQuality.MEDIUM, plays = withoutOpus)).isEqualTo(140)
        assertThat(itagFor(YouTubeAudioQuality.HIGH, plays = withoutOpus)).isEqualTo(140)
        assertThat(itagFor(YouTubeAudioQuality.HIGH, plays = { false })).isNull()
    }

    @Test
    fun `formats of the future are chosen by their bitrate`() {
        val unknown = listOf(48_000, 120_000, 320_000).mapIndexed { index, bitrate ->
            format(900 + index, "audio/webm; codecs=\\\"opus\\\"", bitrate)
        }

        assertThat(itagFor(YouTubeAudioQuality.LOW, unknown)).isEqualTo(900)
        assertThat(itagFor(YouTubeAudioQuality.MEDIUM, unknown)).isEqualTo(901)
        assertThat(itagFor(YouTubeAudioQuality.HIGH, unknown)).isEqualTo(902)
    }

    @Test
    fun `dubbed and compressed versions of a song are not played`() {
        val opus = "audio/webm; codecs=\\\"opus\\\""
        val streams = streamsIn(
            answer(
                listOf(
                    format(251, opus, 130_000, ""","audioTrack":{"audioIsDefault":false}""", length = 1),
                    format(251, opus, 130_000, ""","isDrc":true,"audioTrack":{"audioIsDefault":true}""", length = 2),
                    format(251, opus, 130_000, ""","audioTrack":{"audioIsDefault":true}""", length = 3),
                )
            ),
            "TEST"
        )

        assertThat(streams.map { it.contentLength }).containsExactly(3L)
    }

    @Test
    fun `the loudness is the one of the format, else the one of the song`() {
        val own = format(140, "audio/mp4; codecs=\\\"mp4a.40.2\\\"", 1, ""","loudnessDb":5.27""")
        val none = format(139, "audio/mp4; codecs=\\\"mp4a.40.5\\\"", 1)
        val config = ""","playerConfig":{"audioConfig":{"loudnessDb":2.94,"perceptualLoudnessDb":-11.06}}"""

        val streams = streamsIn(answer(listOf(own, none), config), "TEST")

        assertThat(streams.map { it.loudnessDb }).containsExactly(5.27f, 2.94f).inOrder()
    }

    @Test
    fun `a refusal says whether it is about the song, this connection or the app`() {
        fun failureOf(text: String) = assertThrows<YouTubeException> { streamsIn(json(text), "TEST") }

        val region = failureOf("""{"playabilityStatus":{"status":"UNPLAYABLE","reason":"In deinem Land nicht verfügbar"}}""")
        assertThat(region.problem).isEqualTo(YouTubeProblem.UNAVAILABLE)
        assertThat(region.message).isEqualTo("In deinem Land nicht verfügbar")

        val privateVideo = failureOf(
            """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Bitte melde dich an.","messages":["Dieses Video ist privat."]}}"""
        )
        assertThat(privateVideo.problem).isEqualTo(YouTubeProblem.UNAVAILABLE)
        assertThat(privateVideo.message).isEqualTo("Dieses Video ist privat.")

        val age = failureOf(
            """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Melde dich an","desktopLegacyAgeGateReason":1}}"""
        )
        assertThat(age.problem).isEqualTo(YouTubeProblem.UNAVAILABLE)

        val bot = failureOf(
            """{"playabilityStatus":{"status":"LOGIN_REQUIRED","reason":"Melde dich an, damit wir sehen, dass du kein Bot bist"}}"""
        )
        assertThat(bot.problem).isEqualTo(YouTubeProblem.BLOCKED)

        assertThat(failureOf("""{"playabilityStatus":{"status":"OK"}}""").problem).isEqualTo(YouTubeProblem.CHANGED)
        assertThat(failureOf("{}").problem).isEqualTo(YouTubeProblem.CHANGED)
    }
}
