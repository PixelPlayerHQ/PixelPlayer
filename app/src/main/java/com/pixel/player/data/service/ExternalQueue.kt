package com.pixel.player.data.service

import androidx.media3.common.MediaItem
import com.pixel.player.data.model.Song
import com.pixel.player.data.shuffle.ShuffleRules
import com.pixel.player.utils.QueueUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A queue started outside the app's UI (car, voice, automation, auto play), as it plays. */
internal class ExternalQueue(val items: List<MediaItem>, val startIndex: Int, val isShuffled: Boolean)

/**
 * Orders [items] by the rules of a queue started in the app. It is mixed when no [chosenIndex] is
 * given, which means that a shuffle was asked for, and when shuffle [keepsOn] for new queues; the
 * chosen song then leads. Otherwise it stays as it is. [songOf] tells what [rules] go by.
 */
internal suspend fun orderExternalQueue(
    items: List<MediaItem>,
    chosenIndex: Int?,
    keepsOn: Boolean,
    rules: ShuffleRules,
    songOf: (MediaItem) -> Song,
): ExternalQueue {
    if (items.isEmpty()) return ExternalQueue(items, 0, isShuffled = false)
    if (chosenIndex != null && !keepsOn) return ExternalQueue(items, chosenIndex, isShuffled = false)
    val order = withContext(Dispatchers.Default) {
        QueueUtils.anchoredShuffleOrder(
            currentQueue = items.map(songOf),
            anchorIndex = chosenIndex ?: items.indices.random(),
            startAtZero = true,
            rules = rules
        )
    }
    return ExternalQueue(order.map(items::get), 0, isShuffled = true)
}
