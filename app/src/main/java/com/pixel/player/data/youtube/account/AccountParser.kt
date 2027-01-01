package com.pixel.player.data.youtube.account

import com.pixel.player.data.youtube.YouTubeChannel
import com.pixel.player.data.youtube.innertube.InnerTubeParser
import com.pixel.player.data.youtube.innertube.cleanText
import com.pixel.player.data.youtube.innertube.get
import com.pixel.player.data.youtube.innertube.items
import com.pixel.player.data.youtube.innertube.string
import com.pixel.player.data.youtube.innertube.text
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Reads who is signed in. */
internal object AccountParser {

    /**
     * The channels of the Google account [page] belongs to. A browser can be signed in to several,
     * and the list names them all.
     */
    fun channels(answer: JsonObject, page: DataSyncId): List<YouTubeChannel> {
        val items = ArrayList<JsonElement>()
        collect(answer, CHANNELS, items)
        return items.mapNotNull { item ->
            val tokens = item["serviceEndpoint"]["selectActiveIdentityEndpoint"]["supportedTokens"].items
            val sync = DataSyncId.parse(
                tokens.firstNotNullOfOrNull { it["datasyncIdToken"]["datasyncIdToken"].string },
            )
            if (sync.userId != null && page.userId != null && sync.userId != page.userId) return@mapNotNull null
            if (item["isDisabled"].string == "true") return@mapNotNull null
            val handle = label(item["channelHandle"])
            val pageId = tokens.firstNotNullOfOrNull { it["pageIdToken"]["pageId"].string?.ifBlank { null } }
                ?: sync.pageId
            YouTubeChannel(
                pageId = pageId,
                name = label(item["accountName"]) ?: handle ?: return@mapNotNull null,
                handle = handle,
                avatarUrl = avatar(item),
                isSelected = if (page.userId != null) pageId == page.pageId else item["isSelected"].string == "true",
            )
        }.distinctBy { it.pageId }
    }

    /** The channel a menu was asked for with [pageId], or null if the menu does not name it. */
    fun activeChannel(menu: JsonObject, pageId: String?): YouTubeChannel? {
        val headers = ArrayList<JsonElement>()
        collect(menu, HEADERS, headers)
        val header = headers.firstOrNull()
        return YouTubeChannel(
            pageId = pageId,
            name = label(header["accountName"]) ?: return null,
            handle = label(header["channelHandle"]) ?: label(header["email"]),
            avatarUrl = avatar(header),
            isSelected = true,
        )
    }

    /** These answers wrap the same parts differently on every site, so they are looked for everywhere. */
    private fun collect(element: JsonElement, names: Set<String>, into: MutableList<JsonElement>) {
        when (element) {
            is JsonObject -> element.forEach { (name, value) ->
                if (name in names && value is JsonObject) {
                    into.add(value)
                } else {
                    collect(value, names, into)
                }
            }
            is JsonArray -> element.forEach { collect(it, names, into) }
            else -> Unit
        }
    }

    private fun label(text: JsonElement?): String? =
        text.text ?: text["simpleText"].string?.cleanText()?.ifEmpty { null }

    private fun avatar(holder: JsonElement?): String? =
        holder["accountPhoto"]["thumbnails"].items.lastOrNull()["url"].string?.let { url ->
            InnerTubeParser.largeSquare(if (url.startsWith("//")) "https:$url" else url)
        }

    private val CHANNELS = setOf("accountItem", "accountItemRenderer")
    private val HEADERS = setOf("activeAccountHeaderRenderer")
}
