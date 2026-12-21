package com.lostf1sh.pixelplayeross.data.navidrome.playlist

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
    /** Server playlist id the op changes; null for [Create], which has none yet. */
    val playlistId: String?

    /**
     * Creates the app playlist [pendingAppPlaylistId] on the server. Its name and songs are read
     * when the op runs, so edits made while it waits need no ops of their own.
     */
    data class Create(val pendingAppPlaylistId: String) : NavidromePlaylistOp {
        override val playlistId: String? get() = null
    }

    data class Rename(override val playlistId: String, val name: String) : NavidromePlaylistOp

    data class AddSongs(override val playlistId: String, val songIds: List<String>) : NavidromePlaylistOp

    /** Removes every occurrence of [songIds]. */
    data class RemoveSongs(override val playlistId: String, val songIds: List<String>) : NavidromePlaylistOp

    /** Puts the playlist in the order of [songIds] (see [mergeServerPlaylistOrder]). */
    data class Reorder(override val playlistId: String, val songIds: List<String>) : NavidromePlaylistOp

    data class Delete(override val playlistId: String) : NavidromePlaylistOp
}

/** Appends [op], dropping the queued ops it makes pointless. */
internal fun List<NavidromePlaylistOp>.plusCoalesced(op: NavidromePlaylistOp): List<NavidromePlaylistOp> {
    val kept = when (op) {
        is NavidromePlaylistOp.Delete -> filterNot { it.playlistId == op.playlistId }
        is NavidromePlaylistOp.Rename ->
            filterNot { it is NavidromePlaylistOp.Rename && it.playlistId == op.playlistId }
        is NavidromePlaylistOp.Reorder ->
            filterNot { it is NavidromePlaylistOp.Reorder && it.playlistId == op.playlistId }
        is NavidromePlaylistOp.Create ->
            filterNot { it is NavidromePlaylistOp.Create && it.pendingAppPlaylistId == op.pendingAppPlaylistId }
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
    val beforeSet = before.toHashSet()
    val removed = before.filter { it !in afterSet }.distinct()
    val added = after.filter { it !in beforeSet }
    if (removed.isNotEmpty()) add(NavidromePlaylistOp.RemoveSongs(playlistId, removed))
    if (added.isNotEmpty()) add(NavidromePlaylistOp.AddSongs(playlistId, added))
    // Adds append on the server, so only a different order needs a full rewrite.
    if (before.filter { it in afterSet } + added != after) {
        add(NavidromePlaylistOp.Reorder(playlistId, after))
    }
}

/** 0-based positions in [serverSongIds] that hold one of [songIdsToRemove]. */
internal fun navidromeRemovalIndexes(serverSongIds: List<String>, songIdsToRemove: Collection<String>): List<Int> {
    val remove = songIdsToRemove.toHashSet()
    return serverSongIds.indices.filter { serverSongIds[it] in remove }
}

/**
 * The server playlist [serverSongIds] in the order of [desiredOrder].
 *
 * The app keeps each song once, so the server's duplicates follow their first copy, and songs the
 * app doesn't know (not synced yet, or added elsewhere meanwhile) keep their place at the end.
 */
internal fun mergeServerPlaylistOrder(serverSongIds: List<String>, desiredOrder: List<String>): List<String> {
    val occurrences = serverSongIds.groupingBy { it }.eachCount()
    val placed = HashSet<String>()
    val merged = ArrayList<String>(serverSongIds.size)
    desiredOrder.forEach { id ->
        val count = occurrences[id] ?: return@forEach
        if (placed.add(id)) repeat(count) { merged += id }
    }
    serverSongIds.forEach { id -> if (id !in placed) merged += id }
    return merged
}

internal object NavidromePlaylistOpCodec {
    private const val TYPE = "type"
    private const val PLAYLIST = "playlist"
    private const val PENDING = "pending"
    private const val NAME = "name"
    private const val SONGS = "songs"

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
            is NavidromePlaylistOp.Create -> put(TYPE, "create").put(PENDING, op.pendingAppPlaylistId)
            is NavidromePlaylistOp.Rename -> put(TYPE, "rename").put(PLAYLIST, op.playlistId).put(NAME, op.name)
            is NavidromePlaylistOp.AddSongs -> put(TYPE, "add").put(PLAYLIST, op.playlistId).put(SONGS, JSONArray(op.songIds))
            is NavidromePlaylistOp.RemoveSongs ->
                put(TYPE, "remove").put(PLAYLIST, op.playlistId).put(SONGS, JSONArray(op.songIds))
            is NavidromePlaylistOp.Reorder ->
                put(TYPE, "reorder").put(PLAYLIST, op.playlistId).put(SONGS, JSONArray(op.songIds))
            is NavidromePlaylistOp.Delete -> put(TYPE, "delete").put(PLAYLIST, op.playlistId)
        }
    }

    private fun decode(json: JSONObject): NavidromePlaylistOp? {
        val playlist = json.optString(PLAYLIST)
        val songs = json.optJSONArray(SONGS)?.let { array -> (0 until array.length()).map(array::optString) }.orEmpty()
        return when (json.optString(TYPE)) {
            "create" -> json.optString(PENDING).takeIf { it.isNotEmpty() }?.let(NavidromePlaylistOp::Create)
            "rename" -> NavidromePlaylistOp.Rename(playlist, json.optString(NAME))
            "add" -> NavidromePlaylistOp.AddSongs(playlist, songs)
            "remove" -> NavidromePlaylistOp.RemoveSongs(playlist, songs)
            "reorder" -> NavidromePlaylistOp.Reorder(playlist, songs)
            "delete" -> NavidromePlaylistOp.Delete(playlist)
            else -> null
        }?.takeIf { it is NavidromePlaylistOp.Create || playlist.isNotEmpty() }
    }
}
