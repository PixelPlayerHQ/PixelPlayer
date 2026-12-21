package com.lostf1sh.pixelplayeross.data.navidrome.playback

import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities
import com.lostf1sh.pixelplayeross.data.network.navidrome.SubsonicServerType

/** Target format of a Subsonic `stream` request. [ORIGINAL] sends no transcoding parameters. */
enum class NavidromeStreamFormat(val storageKey: String, val subsonicFormat: String?) {
    ORIGINAL("original", null),
    OPUS("opus", "opus"),
    MP3("mp3", "mp3"),
    AAC("aac", "aac");

    companion object {
        fun fromStorageKey(key: String?): NavidromeStreamFormat =
            entries.firstOrNull { it.storageKey == key } ?: ORIGINAL
    }
}

/**
 * What to ask the server for: the original file, or [format] at [bitRateKbps].
 *
 * Original leaves the choice to the server, so a transcoding configured for PixelPlayer's player
 * entry on the server (Navidrome's per-player settings) still applies.
 */
data class NavidromeTranscodeProfile(
    val format: NavidromeStreamFormat,
    val bitRateKbps: Int
) {
    val isOriginal: Boolean
        get() = format == NavidromeStreamFormat.ORIGINAL

    /** Stable id of this profile, part of every cache key for URLs built with it. */
    val cacheKey: String
        get() = if (isOriginal) ORIGINAL_KEY else "${format.storageKey}-$bitRateKbps"

    /** `stream` parameters for playback; transcoded streams also get an estimated length. */
    fun streamParams(timeOffsetSeconds: Int? = null): SubsonicStreamParams =
        if (isOriginal) {
            SubsonicStreamParams.ORIGINAL
        } else {
            SubsonicStreamParams(
                maxBitRate = bitRateKbps,
                format = format.subsonicFormat,
                estimateContentLength = true,
                timeOffsetSeconds = timeOffsetSeconds
            )
        }

    /** `stream` parameters for an offline download, which needs the exact length, not an estimate. */
    fun downloadParams(): SubsonicStreamParams =
        if (isOriginal) {
            SubsonicStreamParams.ORIGINAL
        } else {
            SubsonicStreamParams(maxBitRate = bitRateKbps, format = format.subsonicFormat)
        }

    /**
     * This profile as [capabilities]' server can serve it: a format the server has no transcoder
     * for becomes the closest one it has, and a server that never transcodes gets [ORIGINAL].
     * Unknown capabilities keep the profile.
     */
    fun resolveFor(capabilities: ServerCapabilities?): NavidromeTranscodeProfile {
        if (isOriginal || capabilities == null) return this
        val supported = capabilities.serverType.supportedTranscodeFormats()
        if (format in supported) return this
        val fallback = FALLBACK_ORDER.firstOrNull { it in supported } ?: return ORIGINAL
        return copy(format = fallback)
    }

    companion object {
        private const val ORIGINAL_KEY = "original"
        const val DEFAULT_BITRATE_KBPS = 128
        val BITRATE_OPTIONS_KBPS = listOf(64, 96, 128, 192, 256, 320)
        val ORIGINAL = NavidromeTranscodeProfile(NavidromeStreamFormat.ORIGINAL, DEFAULT_BITRATE_KBPS)

        /** Opus first: the smallest stream at a given bitrate. */
        private val FALLBACK_ORDER = listOf(
            NavidromeStreamFormat.OPUS,
            NavidromeStreamFormat.AAC,
            NavidromeStreamFormat.MP3
        )

        fun of(formatKey: String?, bitRateKbps: Int?): NavidromeTranscodeProfile = NavidromeTranscodeProfile(
            format = NavidromeStreamFormat.fromStorageKey(formatKey),
            bitRateKbps = bitRateKbps?.takeIf { it in BITRATE_OPTIONS_KBPS } ?: DEFAULT_BITRATE_KBPS
        )
    }
}

/** Transcoding choices: one per network kind, plus offline downloads. */
data class NavidromeTranscodeSettings(
    val unmetered: NavidromeTranscodeProfile = NavidromeTranscodeProfile.ORIGINAL,
    val metered: NavidromeTranscodeProfile = NavidromeTranscodeProfile.ORIGINAL,
    val download: NavidromeTranscodeProfile = NavidromeTranscodeProfile.ORIGINAL
) {
    /** The streaming profile for a network that is [metered] (Android's metered flag, not Wi-Fi). */
    fun forNetwork(metered: Boolean): NavidromeTranscodeProfile = if (metered) this.metered else unmetered
}

/** Parameters of one Subsonic `stream` URL. */
data class SubsonicStreamParams(
    val maxBitRate: Int = 0,
    val format: String? = null,
    val estimateContentLength: Boolean = false,
    val timeOffsetSeconds: Int? = null
) {
    companion object {
        val ORIGINAL = SubsonicStreamParams()
    }
}

/**
 * Formats this server type transcodes to out of the box. Navidrome ships mp3, opus and aac
 * transcodings; gonic and LMS have opus and mp3 profiles; Subsonic and Airsonic(-Advanced)
 * have only the mp3 transcoder by default; Nextcloud Music never transcodes. Other OpenSubsonic
 * servers are given the benefit of the doubt.
 */
fun SubsonicServerType.supportedTranscodeFormats(): Set<NavidromeStreamFormat> = when (this) {
    SubsonicServerType.NAVIDROME, SubsonicServerType.OTHER_OPEN_SUBSONIC ->
        setOf(NavidromeStreamFormat.OPUS, NavidromeStreamFormat.MP3, NavidromeStreamFormat.AAC)
    SubsonicServerType.GONIC, SubsonicServerType.LMS ->
        setOf(NavidromeStreamFormat.OPUS, NavidromeStreamFormat.MP3)
    SubsonicServerType.AIRSONIC, SubsonicServerType.LEGACY -> setOf(NavidromeStreamFormat.MP3)
    SubsonicServerType.NEXTCLOUD_MUSIC -> emptySet()
}
