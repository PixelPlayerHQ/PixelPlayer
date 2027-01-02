package com.pixel.player.desktop.server

import java.util.Collections

/** A song as both fake servers tell about it. */
internal data class FakeSong(
    val id: String,
    val title: String = "Song $id",
    val artist: String = "Artist",
    val album: String = "Album",
    val albumId: String = "al1",
    val track: Int = 1,
    val file: String = "$id.flac",
    val seconds: Int = 180,
    /** When the server saved it last, in seconds since 1970. */
    val savedAt: Long = 0,
    val gainDb: Double = -6.5,
)

/** What [FakeSubsonicServer] and [FakeJellyfinServer] share. The user is `ann`, like all [users] with the password `s3cret&ş`. */
internal abstract class FakeMusicServer : FakeFileServer() {
    val songs: MutableList<FakeSong> = Collections.synchronizedList(ArrayList())
    val favorites: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())
    val users: MutableSet<String> = Collections.synchronizedSet(hashSetOf(USER))
    /** Name to song ids. The name is the id too. */
    val playlists: MutableMap<String, List<String>> = Collections.synchronizedMap(LinkedHashMap())
    /** Plays and states of the playing song, in the words of the server. */
    val reports: MutableList<String> = Collections.synchronizedList(ArrayList())

    /** Any request for a page of songs beyond this one fails. */
    @Volatile var failsAfter = Int.MAX_VALUE

    /** Songs beyond this one are left out of the lists without a word. */
    @Volatile var listsUpTo = Int.MAX_VALUE

    fun fill(count: Int) = repeat(count) { songs += FakeSong("s$it", albumId = "al${it / 10}", album = "Album ${it / 10}", track = it % 10 + 1) }

    fun count(part: String): Int = synchronized(requests) { requests.count { part in it } }

    companion object {
        const val USER = "ann"
        const val PASSWORD = "s3cret&ş"
    }
}
