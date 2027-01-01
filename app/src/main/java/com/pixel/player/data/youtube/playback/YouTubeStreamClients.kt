package com.pixel.player.data.youtube.playback

import com.pixel.player.data.youtube.innertube.InnerTubeClientInfo

/**
 * The player clients that get plain stream addresses without an account or a script, in the order
 * they are asked. When YouTube stops serving one of them, this list is what has to change.
 *
 * Measured on 2027-01-01. Left out on purpose: VISIONOS 1.02 (403 a minute into the song for every
 * third visitor), ANDROID_VR (403 for everything) and IOS, ANDROID and the web clients (no addresses).
 */
internal val YOUTUBE_STREAM_CLIENTS: List<InnerTubeClientInfo> = listOf(
    // AAC and Opus. Refuses videos made for kids.
    streamClient(
        name = "VISIONOS",
        version = "0.1",
        id = 101,
        host = "music.youtube.com",
        userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 14_6) AppleWebKit/605.1.15 (KHTML, like Gecko) " +
            "Version/17.5 Safari/605.1.15",
        "deviceMake" to "Apple",
        "deviceModel" to "RealityDevice14,1",
        "osName" to "VISION_OS",
        "osVersion" to "1.3",
        "platform" to "MOBILE",
    ),
    // AAC only.
    streamClient(
        name = "IOS_PRODUCER",
        version = "0.147.945",
        id = 92,
        host = "youtubei.googleapis.com",
        userAgent = "com.google.ios.youtubeproducer/0.147.945 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
        "deviceMake" to "Apple",
        "deviceModel" to "iPhone16,2",
        "osName" to "iPhone",
        "osVersion" to "18.3.2.22D82",
    ),
)

private fun streamClient(
    name: String,
    version: String,
    id: Int,
    host: String,
    userAgent: String,
    vararg device: Pair<String, String>,
) = InnerTubeClientInfo(
    name = name,
    version = version,
    id = id,
    userAgent = userAgent,
    host = host,
    context = mapOf("userAgent" to userAgent, *device),
)
