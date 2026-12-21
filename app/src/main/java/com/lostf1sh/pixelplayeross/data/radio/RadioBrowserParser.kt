package com.lostf1sh.pixelplayeross.data.radio

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.Locale

/** Station as returned by Radio Browser's `/json/stations/...` endpoints. */
@Serializable
internal data class RadioBrowserStationDto(
    @SerialName("stationuuid") val stationUuid: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("url") val url: String? = null,
    @SerialName("url_resolved") val urlResolved: String? = null,
    @SerialName("homepage") val homepage: String? = null,
    @SerialName("favicon") val favicon: String? = null,
    @SerialName("tags") val tags: String? = null,
    @SerialName("country") val country: String? = null,
    @SerialName("countrycode") val countryCode: String? = null,
    @SerialName("language") val language: String? = null,
    @SerialName("codec") val codec: String? = null,
    @SerialName("bitrate") val bitrate: Int? = null,
    @SerialName("hls") val hls: Int? = null,
    @SerialName("votes") val votes: Int? = null,
    @SerialName("clickcount") val clickCount: Int? = null,
    @SerialName("clicktrend") val clickTrend: Int? = null,
    @SerialName("lastcheckok") val lastCheckOk: Int? = null,
)

@Serializable
internal data class RadioBrowserTagDto(
    @SerialName("name") val name: String? = null,
    @SerialName("stationcount") val stationCount: Int? = null,
)

@Serializable
internal data class RadioBrowserCountryDto(
    @SerialName("name") val name: String? = null,
    @SerialName("iso_3166_1") val code: String? = null,
    @SerialName("stationcount") val stationCount: Int? = null,
)

@Serializable
internal data class RadioBrowserServerDto(
    @SerialName("name") val name: String? = null,
)

/** Answer of `/json/url/{uuid}`, the click counter. */
@Serializable
internal data class RadioBrowserClickDto(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("url") val url: String? = null,
)

/** Turns Radio Browser JSON into [RadioStation]s, skipping entries that cannot be played. */
internal object RadioBrowserParser {

    /** Radio Browser adds fields over time and sends some numbers as strings on older mirrors. */
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
    }

    private const val MAX_TAGS = 8

    private val NON_GENRE_TAGS = setOf(
        "music", "radio", "fm", "am", "online", "online radio", "internet radio", "webradio", "web radio",
        "station", "local", "local radio", "public radio", "community radio", "variety", "free",
        "usa", "us", "united states", "united states of america", "uk", "united kingdom", "england",
        "germany", "deutschland", "france", "españa", "spain", "italia", "italy", "méxico", "mexico",
        "brasil", "brazil", "argentina", "canada", "australia", "russia", "india", "greece", "türkiye",
        "turkey", "netherlands", "poland", "polska", "austria", "switzerland", "belgium", "colombia",
        "chile", "peru", "english", "german", "spanish", "french", "italian", "portuguese",
        "europe", "asia", "africa", "north america", "south america", "south-america", "latin america",
    )

    fun stations(body: String): List<RadioStation> =
        json.decodeFromString<List<RadioBrowserStationDto>>(body)
            .mapNotNull(::toStation)
            .distinctBy { it.uuid }

    /**
     * Tags fit for genre chips. Tags are free text, so the most used ones include places and
     * words every station uses ("usa", "music", "fm"); those are left out.
     */
    fun tags(body: String): List<RadioTag> =
        json.decodeFromString<List<RadioBrowserTagDto>>(body).mapNotNull { dto ->
            val name = dto.name?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            if (name in NON_GENRE_TAGS) return@mapNotNull null
            RadioTag(name = name, stationCount = dto.stationCount ?: 0)
        }.distinctBy { it.name }

    fun countries(body: String): List<RadioCountry> =
        json.decodeFromString<List<RadioBrowserCountryDto>>(body)
            .mapNotNull { dto ->
                val code = dto.code?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 }
                    ?: return@mapNotNull null
                val name = dto.name?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                RadioCountry(code = code, name = name, stationCount = dto.stationCount ?: 0)
            }
            // Mirrors list a country once per spelling; keep the entry with the most stations.
            .groupBy { it.code }
            .map { (_, entries) -> entries.maxBy { it.stationCount } }

    fun serverNames(body: String): List<String> =
        json.decodeFromString<List<RadioBrowserServerDto>>(body).mapNotNull { it.name }

    /** The stream URL the click counter answered with, or null when the click was not counted. */
    fun clickUrl(body: String): String? =
        json.decodeFromString<RadioBrowserClickDto>(body)
            .takeIf { it.ok }
            ?.url
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    fun toStation(dto: RadioBrowserStationDto): RadioStation? {
        val uuid = dto.stationUuid?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val name = dto.name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val streamUrl = (dto.urlResolved?.trim()?.takeIf(::isHttpUrl) ?: dto.url?.trim()?.takeIf(::isHttpUrl))
            ?: return null
        // hidebroken=true already filters these out; older mirrors ignore the parameter.
        if (dto.lastCheckOk == 0) return null
        return RadioStation(
            uuid = uuid,
            name = name,
            streamUrl = streamUrl,
            homepage = dto.homepage?.trim()?.takeIf(::isHttpUrl),
            favicon = dto.favicon?.trim()?.takeIf(::isHttpUrl),
            tags = splitTags(dto.tags),
            country = dto.country?.trim()?.takeIf { it.isNotEmpty() },
            countryCode = dto.countryCode?.trim()?.uppercase(Locale.ROOT)?.takeIf { it.length == 2 },
            language = dto.language?.trim()?.takeIf { it.isNotEmpty() },
            codec = dto.codec?.trim()?.takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) },
            bitrateKbps = (dto.bitrate ?: 0).coerceAtLeast(0),
            isHls = dto.hls == 1 || streamUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true),
            votes = dto.votes ?: 0,
            clickCount = dto.clickCount ?: 0,
            clickTrend = dto.clickTrend ?: 0,
        )
    }

    /** Radio Browser stores tags as one comma separated, user written string. */
    fun splitTags(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(',')
            .asSequence()
            .map { it.trim().lowercase(Locale.ROOT) }
            .filter { it.isNotEmpty() && it.length <= 40 }
            .distinct()
            .take(MAX_TAGS)
            .toList()
    }

    private fun isHttpUrl(value: String): Boolean =
        value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)
}
