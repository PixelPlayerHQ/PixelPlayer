package com.pixel.player.data.navidrome.playlist

import org.json.JSONArray
import org.json.JSONObject

/**
 * One playlist change waiting to reach the Subsonic server.
 *
 * Song ids are server song ids, never app ids, so a queued change stays valid if the app's song
 * ids change. Removals and reorders are stored by song id and turned into server positions only
 * when they run, against the playlist as the server has it then.
 */
sealed interface NavidromePlaylistOp {
    /** Server playlist id the op changes; null for a [Create] the server hasn't acknowledged. */
    val playlistId: String?

    /**
     * Creates the app playlist [pendingAppPlaylistId] on the server. Its name and songs are read
     * when the op runs, so edits made while it waits need no ops of their own.
     *
     * @property sent What the last attempt asked for. Its answer may have been lost, so the next
     *   attempt first looks for a playlist it left on the server.
     * @property refusals How often the server refused in a way that may pass (see
     *   [MAX_CREATE_REFUSALS]).
     * @property createdId The server's id for the playlist it made of [sent]. What is left then is
     *   to move the app playlist to it and to queue the edits made since [sent].
     */
    data class Create(
        val pendingAppPlaylistId: String,
        val sent: SentPlaylist? = null,
        val refusals: Int = 0,
        val createdId: String? = null
    ) : NavidromePlaylistOp {
        override val playlistId: String? get() = createdId
    }

    /**
     * A playlist whose creation was requested.
     *
     * @property existingIds Server playlists that already had this name, so none of them is taken
     *   for the new one.
     */
    data class SentPlaylist(val name: String, val songIds: List<String>, val existingIds: List<String>)

    data class Rename(override val playlistId: String, val name: String) : NavidromePlaylistOp

    data class AddSongs(override val playlistId: String, val songIds: List<String>) : NavidromePlaylistOp

    /** Removes every occurrence of [songIds]. */
    data class RemoveSongs(override val playlistId: String, val songIds: List<String>) : NavidromePlaylistOp

    /**
     * Removes some copies of a song the playlist keeps: [copies], counted from 0, of the [outOf]
     * there were. With another number of copies on the server this was sent already, or the
     * playlist changed there, and nothing is removed.
     */
    data class RemoveCopies(
        override val playlistId: String,
        val songId: String,
        val copies: List<Int>,
        val outOf: Int
    ) : NavidromePlaylistOp

    /** Puts the playlist in the order of [songIds] (see [mergeServerPlaylistOrder]). */
    data class Reorder(override val playlistId: String, val songIds: List<String>) : NavidromePlaylistOp

    data class Delete(override val playlistId: String) : NavidromePlaylistOp
}

/** `source` of a playlist that lives only in the app. */
internal const val LOCAL_PLAYLIST_SOURCE = "LOCAL"

/** How many ambiguous refusals make a playlist creation count as refused for good. */
internal const val MAX_CREATE_REFUSALS = 3

/** Whether [other] is this op, if possibly in a later state (a [NavidromePlaylistOp.Create] records its attempts). */
internal fun NavidromePlaylistOp.isSameOpAs(other: NavidromePlaylistOp): Boolean =
    if (this is NavidromePlaylistOp.Create && other is NavidromePlaylistOp.Create) {
        pendingAppPlaylistId == other.pendingAppPlaylistId
    } else {
        this == other
    }

/** [transform] applied to the queued creation of [pendingAppPlaylistId]. */
internal fun List<NavidromePlaylistOp>.updateCreate(
    pendingAppPlaylistId: String,
    transform: (NavidromePlaylistOp.Create) -> NavidromePlaylistOp.Create
): List<NavidromePlaylistOp> = map { op ->
    if (op is NavidromePlaylistOp.Create && op.pendingAppPlaylistId == pendingAppPlaylistId) transform(op) else op
}

/** Appends [op], dropping the queued ops it makes pointless. */
internal fun List<NavidromePlaylistOp>.plusCoalesced(op: NavidromePlaylistOp): List<NavidromePlaylistOp> {
    val kept = when (op) {
        is NavidromePlaylistOp.Delete -> filterNot { it.playlistId == op.playlistId }
        is NavidromePlaylistOp.Rename ->
            filterNot { it is NavidromePlaylistOp.Rename && it.playlistId == op.playlistId }
        is NavidromePlaylistOp.Reorder ->
            filterNot { it is NavidromePlaylistOp.Reorder && it.playlistId == op.playlistId }
        is NavidromePlaylistOp.Create -> filterNot { it.isSameOpAs(op) }
        else -> this
    }
    return kept + op
}

/**
 * The server ops that turn a playlist named [beforeName] with songs [before] into [afterName] /
 * [after]. All lists hold server song ids.
 */
internal fun navidromePlaylistEditOps(
    playlistId: String,
    beforeName: String,
    before: List<String>,
    afterName: String,
    after: List<String>
): List<NavidromePlaylistOp> = buildList {
    if (afterName.isNotBlank() && afterName != beforeName) {
        add(NavidromePlaylistOp.Rename(playlistId, afterName))
    }
    val afterSet = after.toHashSet()
    val copiesBefore = before.groupingBy { it }.eachCount()
    val removed = before.filter { it !in afterSet }.distinct()
    val removedCopies = removedCopies(before, after)
    val added = after.filter { it !in copiesBefore }
    if (removed.isNotEmpty()) add(NavidromePlaylistOp.RemoveSongs(playlistId, removed))
    removedCopies.forEach { (songId, copies) ->
        add(NavidromePlaylistOp.RemoveCopies(playlistId, songId, copies, outOf = copiesBefore.getValue(songId)))
    }
    if (added.isNotEmpty()) add(NavidromePlaylistOp.AddSongs(playlistId, added))
    // Adds append on the server, so only a different order needs a full rewrite.
    val copiesSeen = HashMap<String, Int>()
    val kept = before.filter { id ->
        val copy = copiesSeen.merge(id, 1, Int::plus)!! - 1
        id in afterSet && removedCopies[id]?.contains(copy) != true
    }
    if (kept + added != after) {
        add(NavidromePlaylistOp.Reorder(playlistId, after))
    }
}

/**
 * The copies, counted from 0, that songs in both lists lost between [before] and [after]. Copies
 * are alike, so when the lists don't tell which ones went, the last ones count as gone.
 */
private fun removedCopies(before: List<String>, after: List<String>): Map<String, List<Int>> {
    val copiesBefore = before.groupingBy { it }.eachCount()
    val copiesAfter = after.groupingBy { it }.eachCount()
    val missing = copiesAfter.mapValues { (id, count) -> (copiesBefore[id] ?: 0) - count }.filterValues { it > 0 }
    if (missing.isEmpty()) return emptyMap()

    val copiesSeen = HashMap<String, Int>()
    val passedOver = HashMap<String, MutableList<Int>>()
    var next = 0
    before.forEach { id ->
        val copy = copiesSeen.merge(id, 1, Int::plus)!! - 1
        if (after.getOrNull(next) == id) next++ else passedOver.getOrPut(id) { ArrayList() } += copy
    }
    return missing.mapValues { (id, count) ->
        val copies = copiesBefore.getValue(id)
        passedOver[id]?.takeIf { it.size == count } ?: (copies - count until copies).toList()
    }
}

/**
 * The songs of [songIdsToAdd] the playlist [serverSongIds] still lacks. The app only adds songs a
 * playlist doesn't have, so one that is already there is an earlier attempt whose answer was lost.
 */
internal fun missingServerSongs(serverSongIds: List<String>, songIdsToAdd: List<String>): List<String> {
    val present = serverSongIds.toHashSet()
    return songIdsToAdd.filter { it !in present }
}

/** 0-based positions in [serverSongIds] that hold one of [songIdsToRemove]. */
internal fun navidromeRemovalIndexes(serverSongIds: List<String>, songIdsToRemove: Collection<String>): List<Int> {
    val remove = songIdsToRemove.toHashSet()
    return serverSongIds.indices.filter { serverSongIds[it] in remove }
}

/** 0-based positions in [serverSongIds] of the copies [op] removes. */
internal fun removedCopyIndexes(serverSongIds: List<String>, op: NavidromePlaylistOp.RemoveCopies): List<Int> {
    val copies = serverSongIds.indices.filter { serverSongIds[it] == op.songId }
    return if (copies.size == op.outOf) op.copies.mapNotNull(copies::getOrNull) else emptyList()
}

/**
 * The server playlist [serverSongIds] in the order of [desiredOrder].
 *
 * The app may not know every entry (not synced yet, or added elsewhere meanwhile): further copies
 * of a song follow the last one the app knows, and other songs keep their place at the end.
 */
internal fun mergeServerPlaylistOrder(serverSongIds: List<String>, desiredOrder: List<String>): List<String> {
    val onServer = HashMap<String, Int>()
    serverSongIds.forEach { onServer.merge(it, 1, Int::plus) }
    val desired = HashMap<String, Int>()
    desiredOrder.forEach { desired.merge(it, 1, Int::plus) }
    val merged = ArrayList<String>(serverSongIds.size)
    desiredOrder.forEach { id ->
        val left = onServer[id] ?: return@forEach
        val isLastDesired = desired.merge(id, -1, Int::plus) == 0
        val count = if (isLastDesired) left else minOf(left, 1)
        repeat(count) { merged += id }
        onServer[id] = left - count
    }
    val known = desired.keys
    serverSongIds.forEach { id -> if (id !in known) merged += id }
    return merged
}

internal object NavidromePlaylistOpCodec {
    private const val TYPE = "type"
    private const val PLAYLIST = "playlist"
    private const val PENDING = "pending"
    private const val NAME = "name"
    private const val SONGS = "songs"
    private const val SENT = "sent"
    private const val EXISTING = "existing"
    private const val REFUSALS = "refusals"
    private const val CREATED = "created"
    private const val SONG = "song"
    private const val COPIES = "copies"
    private const val OUT_OF = "outOf"

    fun encode(ops: List<NavidromePlaylistOp>): String = JSONArray().apply {
        ops.forEach { op -> put(encode(op)) }
    }.toString()

    /** Decodes [json]; entries it can't read are skipped. */
    fun decode(json: String?): List<NavidromePlaylistOp> {
        if (json.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            array.optJSONObject(index)?.let(::decode)
        }
    }

    private fun encode(op: NavidromePlaylistOp): JSONObject = JSONObject().apply {
        when (op) {
            is NavidromePlaylistOp.Create -> {
                put(TYPE, "create").put(PENDING, op.pendingAppPlaylistId).put(REFUSALS, op.refusals)
                    .putOpt(CREATED, op.createdId)
                op.sent?.let { sent ->
                    val json = JSONObject()
                        .put(NAME, sent.name)
                        .put(SONGS, JSONArray(sent.songIds))
                        .put(EXISTING, JSONArray(sent.existingIds))
                    put(SENT, json)
                }
            }
            is NavidromePlaylistOp.Rename -> put(TYPE, "rename").put(PLAYLIST, op.playlistId).put(NAME, op.name)
            is NavidromePlaylistOp.AddSongs -> put(TYPE, "add").put(PLAYLIST, op.playlistId).put(SONGS, JSONArray(op.songIds))
            is NavidromePlaylistOp.RemoveSongs ->
                put(TYPE, "remove").put(PLAYLIST, op.playlistId).put(SONGS, JSONArray(op.songIds))
            is NavidromePlaylistOp.RemoveCopies ->
                put(TYPE, "removeCopies").put(PLAYLIST, op.playlistId).put(SONG, op.songId)
                    .put(COPIES, JSONArray(op.copies)).put(OUT_OF, op.outOf)
            is NavidromePlaylistOp.Reorder ->
                put(TYPE, "reorder").put(PLAYLIST, op.playlistId).put(SONGS, JSONArray(op.songIds))
            is NavidromePlaylistOp.Delete -> put(TYPE, "delete").put(PLAYLIST, op.playlistId)
        }
    }

    private fun decode(json: JSONObject): NavidromePlaylistOp? {
        val playlist = json.optString(PLAYLIST)
        val songs = json.strings(SONGS)
        return when (json.optString(TYPE)) {
            "create" -> json.optString(PENDING).takeIf { it.isNotEmpty() }?.let { pendingId ->
                val sent = json.optJSONObject(SENT)
                    ?.let { NavidromePlaylistOp.SentPlaylist(it.optString(NAME), it.strings(SONGS), it.strings(EXISTING)) }
                NavidromePlaylistOp.Create(
                    pendingId, sent, json.optInt(REFUSALS), json.optString(CREATED).takeIf { it.isNotEmpty() }
                )
            }
            "rename" -> NavidromePlaylistOp.Rename(playlist, json.optString(NAME))
            "add" -> NavidromePlaylistOp.AddSongs(playlist, songs)
            "remove" -> NavidromePlaylistOp.RemoveSongs(playlist, songs)
            "removeCopies" -> NavidromePlaylistOp.RemoveCopies(
                playlist,
                json.optString(SONG),
                json.optJSONArray(COPIES)?.let { copies -> (0 until copies.length()).map(copies::optInt) }.orEmpty(),
                json.optInt(OUT_OF)
            )
            "reorder" -> NavidromePlaylistOp.Reorder(playlist, songs)
            "delete" -> NavidromePlaylistOp.Delete(playlist)
            else -> null
        }?.takeIf { it is NavidromePlaylistOp.Create || playlist.isNotEmpty() }
    }

    private fun JSONObject.strings(key: String): List<String> =
        optJSONArray(key)?.let { array -> (0 until array.length()).map(array::optString) }.orEmpty()
}
