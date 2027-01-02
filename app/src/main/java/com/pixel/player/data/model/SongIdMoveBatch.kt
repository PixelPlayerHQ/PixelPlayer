package com.pixel.player.data.model

/** A song that got a new id. [title] and [durationMs] tell it from the song that had [newId] before. */
data class SongIdMove(val oldId: String, val newId: String, val title: String, val durationMs: Long)

/**
 * Songs that got new ids at the same moment. The ids can overlap: song 5 becomes 7 while 7 becomes
 * 5. So the ids alone don't show whether a list already follows a batch: a store of ids has to keep
 * the [key] of the batches it applied, and a list of songs uses [newIdOf] with their details.
 */
class SongIdMoveBatch(val key: String, moves: List<SongIdMove>) {
    private val byOldId = moves.associateBy { it.oldId }
    private val byNewId = moves.associateBy { it.newId }

    val oldIds: Set<String> get() = byOldId.keys

    fun newIdOf(songId: String): String = byOldId[songId]?.newId ?: songId

    /**
     * The id now of the song listed as [songId] with this [title] and [durationMs], which stays
     * the same when the list already has its new id.
     */
    fun newIdOf(songId: String, title: String?, durationMs: Long?): String {
        val move = byOldId[songId] ?: return songId
        val isAlreadyMoved = !move.describes(title, durationMs) &&
            byNewId[songId]?.describes(title, durationMs) == true
        return if (isAlreadyMoved) songId else move.newId
    }

    private fun SongIdMove.describes(title: String?, durationMs: Long?): Boolean =
        this.title.trim() == title?.trim() && (durationMs == null || durationMs == this.durationMs)
}

/** The id [songId] has after all of these batches. */
fun List<SongIdMoveBatch>.newIdOf(songId: String, title: String?, durationMs: Long?): String =
    fold(songId) { id, batch -> batch.newIdOf(id, title, durationMs) }

/** This saved queue with the ids its songs have now. [move] gives an item whose id changed the new one. */
fun PlaybackQueueSnapshot.withNewSongIds(
    batches: List<SongIdMoveBatch>,
    move: (item: PlaybackQueueItemSnapshot, newId: String) -> PlaybackQueueItemSnapshot
): PlaybackQueueSnapshot {
    val moved = items.map { item ->
        val newId = batches.newIdOf(item.mediaId, item.title, item.durationMs)
        if (newId == item.mediaId) item else move(item, newId)
    }
    val current = currentIndex.takeIf { items.getOrNull(it)?.mediaId == currentMediaId }
        ?: items.indexOfFirst { it.mediaId == currentMediaId }
    return copy(
        items = moved,
        currentMediaId = moved.getOrNull(current)?.mediaId ?: currentMediaId,
        radioSeedId = radioSeedId?.let { seed ->
            moved.getOrNull(items.indexOfFirst { it.mediaId == seed })?.mediaId ?: seed
        }
    )
}
