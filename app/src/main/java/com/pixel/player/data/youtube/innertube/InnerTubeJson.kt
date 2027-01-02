package com.pixel.player.data.youtube.innertube

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Walks through InnerTube answers. A step that does not exist gives null instead of an error, so
// that a path can be written down in one line.

internal operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.get(key)

internal operator fun JsonElement?.get(index: Int): JsonElement? = (this as? JsonArray)?.getOrNull(index)

/** The elements of an array; none for anything else. */
internal val JsonElement?.items: List<JsonElement> get() = this as? JsonArray ?: emptyList()

internal val JsonElement?.string: String? get() = (this as? JsonPrimitive)?.contentOrNull

/** A formatted text without its formatting, or null when it is missing or empty. */
internal val JsonElement?.text: String?
    get() = this["runs"].items.joinToString("") { it["text"].string.orEmpty() }.cleanText().ifEmpty { null }

/** Without the invisible marks that Arabic and Hebrew answers put around Latin names. */
internal fun String.cleanText(): String =
    (if (any(Char::isDirectionMark)) filterNot(Char::isDirectionMark) else this).trim()

private fun Char.isDirectionMark(): Boolean =
    this in '\u200E'..'\u200F' || this in '\u202A'..'\u202E' || this in '\u2066'..'\u2069'
