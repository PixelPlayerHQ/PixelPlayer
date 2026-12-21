package com.lostf1sh.pixelplayeross.data.navidrome

import java.security.MessageDigest
import kotlin.math.absoluteValue

/**
 * Unified library ids of Navidrome / Subsonic songs, albums and artists.
 *
 * Songs and albums take 60 bits of SHA-256 over (account, server id) and sit in their own ranges
 * below -2^60, far from local (positive) and Jellyfin ids (around -1.2e13): 50,000 songs collide
 * with odds of about 1 in 10^9, where the old 31-bit hash of the server id alone collided with
 * odds of about 44 %.
 *
 * The account migrated from the single-server version keeps the ids it already had (see
 * [NavidromeAccountRecord.legacyIds]); [legacySongId] and [legacyAlbumId] are those old formulas.
 * Artists are shared by name across accounts, as before.
 */
object NavidromeUnifiedIds {
    private const val MASK_60 = (1L shl 60) - 1
    /** Songs: [-(2^61 - 1), -2^60]. */
    private const val SONG_BASE = 1L shl 60
    /** Albums: [-(2^61 + 2^60 - 1), -2^61]. */
    private const val ALBUM_BASE = 1L shl 61

    private const val LEGACY_SONG_ID_OFFSET = 9_000_000_000_000L
    private const val LEGACY_ALBUM_ID_OFFSET = 10_000_000_000_000L
    private const val ARTIST_ID_OFFSET = 11_000_000_000_000L

    private val digest = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-256") }

    fun songId(accountId: String, navidromeId: String): Long =
        -(SONG_BASE + hash60("song", accountId, navidromeId))

    /** An album by its server id, or by its name when the server gives none. */
    fun albumId(accountId: String, albumId: String?, albumName: String): Long {
        val key = if (!albumId.isNullOrBlank()) "id:$albumId" else "name:${albumName.lowercase()}"
        return -(ALBUM_BASE + hash60("album", accountId, key))
    }

    fun legacySongId(navidromeId: String): Long =
        -(LEGACY_SONG_ID_OFFSET + navidromeId.hashCode().toLong().absoluteValue)

    fun legacyAlbumId(albumId: String?, albumName: String): Long {
        val normalized = if (!albumId.isNullOrBlank()) {
            albumId.hashCode().toLong().absoluteValue
        } else {
            albumName.lowercase().hashCode().toLong().absoluteValue
        }
        return -(LEGACY_ALBUM_ID_OFFSET + normalized)
    }

    fun artistId(artistName: String): Long =
        -(ARTIST_ID_OFFSET + artistName.lowercase().hashCode().toLong().absoluteValue)

    /** Whether [id] is a song id this object derives for a non-legacy account. */
    fun isDerivedSongId(id: Long): Boolean = id <= -SONG_BASE && id > -ALBUM_BASE

    private fun hash60(kind: String, accountId: String, value: String): Long {
        val md = digest.get()!!
        md.reset()
        md.update(kind.toByteArray(Charsets.UTF_8))
        md.update(0)
        md.update(accountId.toByteArray(Charsets.UTF_8))
        md.update(0)
        val bytes = md.digest(value.toByteArray(Charsets.UTF_8))
        var result = 0L
        for (i in 0 until 8) result = (result shl 8) or (bytes[i].toLong() and 0xFF)
        return result and MASK_60
    }
}
