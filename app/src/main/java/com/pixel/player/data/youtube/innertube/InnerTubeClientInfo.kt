package com.pixel.player.data.youtube.innertube

/** An app of YouTube's own that a request claims to come from. */
data class InnerTubeClientInfo(
    val name: String,
    val version: String,
    /** The number of [name] in the `X-YouTube-Client-Name` header. */
    val id: Int,
    val userAgent: String,
    val host: String = "music.youtube.com",
    /** Further fields of `context.client`, such as `deviceMake` or `osName`. */
    val context: Map<String, String> = emptyMap(),
) {
    companion object {
        /** The YouTube Music website: search, browsing and radio. */
        val WEB_REMIX = InnerTubeClientInfo(
            name = "WEB_REMIX",
            version = "1.20261215.01.00",
            id = 67,
            userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0",
        )
    }
}
