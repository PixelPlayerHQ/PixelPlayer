package com.pixel.player.data.backup.module

import android.content.Context
import com.google.gson.GsonBuilder
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.PlaylistChange
import com.pixel.player.data.database.PlaylistEdit
import com.pixel.player.data.database.SongSummary
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SMART_PLAYLIST_SOURCE_LEGACY
import com.pixel.player.data.model.SmartPlaylistRule
import com.pixel.player.data.model.isAppPlaylistSource
import com.pixel.player.data.model.toPlaylistSource
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.PreferenceBackupEntry
import com.pixel.player.data.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path

class PlaylistsModuleHandlerTest {
    @TempDir lateinit var tempDir: Path

    private val gson = GsonBuilder().serializeNulls().create()
    private val musicDao = mockk<MusicDao>(relaxed = true)
    private val playlists = mockk<PlaylistPreferencesRepository>(relaxed = true)
    private val preferences = mockk<UserPreferencesRepository>(relaxed = true)

    private fun summary(id: Long, title: String) = SongSummary(id, title, "Artist", "Album", 200_000)

    private val context = mockk<Context> { every { filesDir } answers { tempDir.toFile() } }
    private val pendingStore = PendingRestoreStore(context)

    private fun handler() = PlaylistsModuleHandler(
        context, playlists, preferences, BackupSongResolver(musicDao), pendingStore, gson
    )

    private val pendingFile: File
        get() = File(tempDir.toFile(), "pending_restore/playlists.json").apply { parentFile?.mkdirs() }

    /** The song orders the last restore or rollback saved. */
    private var storedModes = emptyMap<String, String>()

    /** The order of the playlists the last restore or rollback saved. */
    private var storedCustomOrder = emptyList<String>()

    init {
        every { playlists.playlistsCustomOrderFlow } answers { flowOf(storedCustomOrder) }
        coEvery { playlists.setPlaylistsCustomOrder(any()) } answers { storedCustomOrder = firstArg() }
        coEvery { playlists.restorePlaylistsCustomOrder(any()) } answers { storedCustomOrder = firstArg() }
        every { playlists.playlistSongOrderModesFlow } answers { flowOf(storedModes) }
        every { playlists.playlistsSortOptionFlow } returns flowOf("name_az")
        coEvery { playlists.setPlaylistSongOrderModes(any()) } answers { storedModes = firstArg() }
    }

    /** The saved playlists, kept by the repository fake from [storePlaylistsInMemory]. */
    private var stored = emptyList<Playlist>()

    private fun storePlaylistsInMemory() {
        coEvery { playlists.getPlaylistsOnce() } answers { stored }
        coEvery { playlists.replaceAllPlaylists(any()) } answers { stored = firstArg() }
        coEvery { playlists.replaceAppPlaylists(any()) } answers {
            stored = stored.filterNot { isAppPlaylistSource(it.source) } + firstArg<List<Playlist>>()
        }
        coEvery { playlists.editPlaylist(any(), any(), any()) } answers {
            editStoredPlaylist(firstArg(), keepDate = secondArg(), change = thirdArg())
        }
    }

    /** Like the real repository: an edit dates the playlist now unless told not to. */
    private fun editStoredPlaylist(playlistId: String, keepDate: Boolean, change: PlaylistChange): PlaylistEdit? {
        val before = stored.find { it.id == playlistId } ?: return null
        val changed = change.applyTo(before) ?: return null
        val after = if (keepDate || changed == before) changed else changed.copy(lastModified = System.currentTimeMillis())
        stored = stored.map { if (it.id == playlistId) after else it }
        return PlaylistEdit(before, after)
    }

    private fun metadata(title: String) = BackupSongMetadata(title, "Artist", "Album", 200_000)

    /**
     * A backup of one "road" playlist holding [songIds], where song "1" is titled the first of
     * [titles], "2" the second, and so on. By default each song is in it once, in that order.
     */
    private fun roadTripBackup(
        vararg titles: String,
        songIds: List<String> = titles.indices.map { (it + 1).toString() },
        source: String = "LOCAL",
    ): String {
        val playlist = mapOf(
            "id" to "road",
            "name" to "Road trip",
            "songIds" to songIds,
            "source" to source,
            "createdAt" to BACKUP_TIME,
            "lastModified" to BACKUP_TIME,
        )
        val songMetadata = titles.withIndex().associate { (index, title) ->
            (index + 1).toString() to metadata(title)
        }
        return gson.toJson(mapOf("playlists" to listOf(playlist), "songMetadata" to songMetadata))
    }

    @Test
    fun `playlists keep their name and order across device ids`() = runTest {
        val handler = handler()
        val local = Playlist("road", "Road trip", listOf("2", "1"))
        val smart = local.copy(id = "smart", source = SMART_PLAYLIST_SOURCE_LEGACY)
        coEvery { playlists.getPlaylistsOnce() } returns listOf(local, smart)
        storedModes = mapOf("road" to "custom")
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(1, "One"), summary(2, "Two"))
        val payload = handler.export()

        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.restore(payload)

        coVerify {
            playlists.replaceAppPlaylists(
                listOf(
                    local.copy(songIds = listOf("42", "41")),
                    smart.copy(songIds = listOf("42", "41")),
                )
            )
            playlists.setPlaylistSongOrderModes(mapOf("road" to "custom"))
        }
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `songs restored before the library scan are filled in once a sync finishes`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()

        // Fresh install: nothing scanned yet.
        coEvery { musicDao.getAllLocalSongSummaries() } returns emptyList()
        handler.restore(roadTripBackup("One", "Two"))
        assertEquals(emptyList<String>(), stored.single().songIds)
        assertTrue(pendingFile.exists())

        // The first scan indexes the songs under this device's ids.
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.applyPending(pendingStore)
        assertEquals(listOf("41", "42"), stored.single().songIds)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a song the backup repeats is filled in as often as it repeats`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns emptyList()
        handler.restore(roadTripBackup("One", "Two", songIds = listOf("1", "2", "1")))
        assertEquals(emptyList<String>(), stored.single().songIds)

        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.applyPending(pendingStore)

        assertEquals(listOf("41", "42", "41"), stored.single().songIds)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `songs found later go after the right copy of a repeated song`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.restore(
            roadTripBackup("One", "Two", "Three", "Four", songIds = listOf("1", "3", "2", "1", "4"))
        )
        assertEquals(listOf("41", "42", "41"), stored.single().songIds)

        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(
            summary(41, "One"), summary(42, "Two"), summary(43, "Three"), summary(44, "Four")
        )
        handler.applyPending(pendingStore)

        assertEquals(listOf("41", "43", "42", "41", "44"), stored.single().songIds)
    }

    @Test
    fun `a song the user added before it resolved isn't added again`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        // Two songs called Two match the backup's equally well, so neither is picked.
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(
            summary(41, "One"), summary(42, "Two"), summary(52, "Two")
        )
        handler.restore(roadTripBackup("One", "Two"))
        assertEquals(listOf("41"), stored.single().songIds)

        // The user adds the right one, and the other is deleted, so the backup's Two now matches it.
        stored = listOf(stored.single().copy(songIds = listOf("41", "42")))
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.applyPending(pendingStore)

        assertEquals(listOf("41", "42"), stored.single().songIds)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `filling in a restored playlist keeps its date and a rename made meanwhile`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns emptyList()
        handler.restore(roadTripBackup("One", "Two"))

        // The user renames the playlist right after the retry reads it.
        coEvery { playlists.getPlaylistsOnce() } answers {
            stored.also { stored = stored.map { it.copy(name = "Summer road trip") } }
        }
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.applyPending(pendingStore)

        val playlist = stored.single()
        assertEquals(listOf("41", "42"), playlist.songIds)
        assertEquals("Summer road trip", playlist.name)
        // Playlists sorted by date stay in their restored order.
        assertEquals(BACKUP_TIME, playlist.lastModified)
    }

    @Test
    fun `a song removed after a sync added it stays removed while another is still missing`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"))
        handler.restore(roadTripBackup("One", "Two", "Three"))
        assertEquals(listOf("41"), stored.single().songIds)

        // A sync finds Two, but Three isn't on this device.
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.applyPending(pendingStore)
        assertEquals(listOf("41", "42"), stored.single().songIds)
        assertTrue(pendingFile.exists())

        stored = listOf(stored.single().copy(songIds = listOf("41")))
        handler.applyPending(pendingStore)

        assertEquals(listOf("41"), stored.single().songIds)
        assertTrue(pendingFile.exists())
    }

    @Test
    fun `a restored playlist deleted before its songs resolve is skipped`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"))
        handler.restore(roadTripBackup("One", "Two"))
        assertTrue(pendingFile.exists())

        stored = emptyList()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.applyPending(pendingStore)

        assertEquals(emptyList<Playlist>(), stored)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a smart playlist with a rule isn't filled in from the backup`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"))
        handler.restore(roadTripBackup("One", "Two", source = SmartPlaylistRule.TOP_PLAYED.toPlaylistSource()))
        assertEquals(listOf("41"), stored.single().songIds)

        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.applyPending(pendingStore)

        // The rule rebuilds its songs; the backup's would be stale.
        assertEquals(listOf("41"), stored.single().songIds)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a legacy restore drops the pending restore it replaces`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns emptyList()
        handler.restore(roadTripBackup("One", "Two"))
        assertTrue(pendingFile.exists())

        val legacyPlaylist = Playlist(
            "mix", "Old mix", listOf("7"), createdAt = BACKUP_TIME, lastModified = BACKUP_TIME
        )
        val legacyEntry = PreferenceBackupEntry(
            key = PlaylistsModuleHandler.LEGACY_USER_PLAYLISTS_KEY,
            type = "string",
            stringValue = gson.toJson(listOf(legacyPlaylist)),
        )
        handler.restore(gson.toJson(listOf(legacyEntry)))

        assertEquals(listOf(legacyPlaylist), stored)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a song removed from a partly restored playlist stays removed after the next sync`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        // Three isn't on this device, so the restore stays pending.
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.restore(roadTripBackup("One", "Two", "Three"))
        assertEquals(listOf("41", "42"), stored.single().songIds)
        assertTrue(pendingFile.exists())

        stored = listOf(stored.single().copy(songIds = listOf("41")))
        handler.applyPending(pendingStore)

        assertEquals(listOf("41"), stored.single().songIds)
    }

    @Test
    fun `songs found by a later sync are added around the user's edits`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"))
        handler.restore(roadTripBackup("One", "Two", "Three"))
        assertEquals(listOf("41"), stored.single().songIds)

        stored = listOf(stored.single().copy(songIds = listOf("41", "99")))
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(
            summary(41, "One"), summary(42, "Two"), summary(43, "Three"), summary(99, "Added later")
        )
        handler.applyPending(pendingStore)

        assertEquals(listOf("41", "42", "43", "99"), stored.single().songIds)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a backup song without metadata doesn't leave the restore pending`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        // Song 9 was deleted before the backup was made, so the backup can't describe it.
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.restore(roadTripBackup("One", "Two", songIds = listOf("1", "9", "2")))

        assertEquals(listOf("41", "42"), stored.single().songIds)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a restore stops waiting once only songs without metadata are missing`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"))
        handler.restore(roadTripBackup("One", "Two", songIds = listOf("1", "9", "2")))
        assertEquals(listOf("41"), stored.single().songIds)
        assertTrue(pendingFile.exists())

        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler.applyPending(pendingStore)

        assertEquals(listOf("41", "42"), stored.single().songIds)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a pending restore waiting only on a song without metadata is dropped unfilled`() = runTest {
        storePlaylistsInMemory()
        stored = listOf(Playlist("road", "Road trip", listOf("41")))
        pendingFile.writeText(
            gson.toJson(
                mapOf(
                    "playlists" to listOf(Playlist("road", "Road trip", listOf("1", "9"))),
                    "songMetadata" to mapOf("1" to metadata("One")),
                    "unresolvedSongIds" to listOf("9"),
                )
            )
        )
        // This library's song 9 isn't the one the backup's playlist had under that id.
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(9, "Nine"))
        handler().applyPending(pendingStore)

        assertEquals(listOf("41"), stored.single().songIds)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a retry that fails keeps the pending restore for the next sync`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"))
        val backup = mapOf(
            "playlists" to listOf(
                Playlist("road", "Road trip", listOf("1", "2")),
                Playlist("gym", "Gym", listOf("2", "1")),
            ),
            "songMetadata" to mapOf("1" to metadata("One"), "2" to metadata("Two")),
        )
        handler.restore(gson.toJson(backup))
        assertEquals(listOf(listOf("41"), listOf("41")), stored.map { it.songIds })

        // The retry fills in the first playlist, then the database fails on the second.
        var gymWritesFail = true
        coEvery { playlists.editPlaylist("gym", any(), any()) } answers {
            check(!gymWritesFail) { "database is locked" }
            editStoredPlaylist(firstArg(), keepDate = secondArg(), change = thirdArg())
        }
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        assertTrue(runCatching { handler.applyPending(pendingStore) }.isFailure)
        assertEquals(listOf(listOf("41", "42"), listOf("41")), stored.map { it.songIds })
        assertTrue(pendingFile.exists())

        // The next sync still retries, and the song already added to the first isn't added twice.
        gymWritesFail = false
        handler.applyPending(pendingStore)

        assertEquals(listOf(listOf("41", "42"), listOf("42", "41")), stored.map { it.songIds })
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a pending file cut off mid-write is dropped`() = runTest {
        storePlaylistsInMemory()
        stored = listOf(Playlist("road", "Road trip", listOf("41")))
        pendingFile.writeText("""{"playlists":[{"id":"road","songIds":["1",""")
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        handler().applyPending(pendingStore)

        assertEquals(listOf("41"), stored.single().songIds)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `a pending restore that can't be rewritten is still filled in by the next sync`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"))
        handler.restore(roadTripBackup("One", "Two", "Three"))
        val savedPending = pendingFile.readText()

        // A sync finds Two, but saving what's still missing fails, as on a full disk.
        blockPendingWrites()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"), summary(42, "Two"))
        assertTrue(runCatching { handler.applyPending(pendingStore) }.isFailure)
        assertEquals(listOf("41", "42"), stored.single().songIds)
        assertEquals(savedPending, pendingFile.readText())

        unblockPendingWrites()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(
            summary(41, "One"), summary(42, "Two"), summary(43, "Three")
        )
        handler.applyPending(pendingStore)

        // Two, which the earlier file still lists, isn't added a second time.
        assertEquals(listOf("41", "42", "43"), stored.single().songIds)
        assertFalse(pendingFile.exists())
    }

    @Test
    fun `server songs in local playlists survive a restore before their account is signed in`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        stored = listOf(Playlist("road", "Road trip", listOf("-9000000000042", "1", "navidrome_acc:7", "jellyfin_x")))
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(1, "One"))
        val payload = handler.export()

        stored = emptyList()
        coEvery { musicDao.getAllLocalSongSummaries() } returns emptyList()
        handler.restore(payload)
        assertEquals(listOf("-9000000000042", "navidrome_acc:7", "jellyfin_x"), stored.single().songIds)

        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"))
        handler.applyPending(pendingStore)
        assertEquals(listOf("-9000000000042", "41", "navidrome_acc:7", "jellyfin_x"), stored.single().songIds)
    }

    @Test
    fun `a restore keeps server playlists and a rollback puts everything back`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        val server = Playlist("navidrome_playlist:1", "Server", listOf("-5"), source = "NAVIDROME")
        val old = Playlist("old", "Old", listOf("41"))
        stored = listOf(old, server)
        storedModes = mapOf("old" to "manual", server.id to "title")
        val snapshot = handler.snapshot()

        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"))
        handler.restore(roadTripBackup("One"))
        assertEquals(setOf("road", server.id), stored.map { it.id }.toSet())
        assertEquals(mapOf(server.id to "title"), storedModes)

        handler.rollback(snapshot)
        assertEquals(listOf(old, server), stored)
        assertEquals(mapOf("old" to "manual", server.id to "title"), storedModes)
    }

    @Test
    fun `the order of the playlists comes back, and a rollback puts the replaced one back`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        val server = Playlist("navidrome_playlist:1", "Server", listOf("-5"), source = "NAVIDROME")
        stored = listOf(Playlist("a", "A", listOf("-5")), Playlist("b", "B", listOf("-5")))
        storedCustomOrder = listOf("b", "a")
        val payload = handler.export()

        stored = stored + server
        storedCustomOrder = listOf(server.id, "a", "gone", "b")
        val snapshot = handler.snapshot()
        handler.restore(payload)
        assertEquals(listOf("b", "a"), storedCustomOrder)

        handler.rollback(snapshot)
        assertEquals(listOf(server.id, "a", "gone", "b"), storedCustomOrder)
    }

    @Test
    fun `a backup from before the custom order leaves it alone`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41, "One"))
        storedCustomOrder = listOf("road", "other")

        handler.restore(roadTripBackup("One"))

        assertEquals(listOf("road", "other"), storedCustomOrder)
    }

    @Test
    fun `a cover is restored without touching the file of the current one`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        val cover = File(tempDir.toFile(), "playlist_cover_road.jpg").apply { writeText("backed up") }
        stored = listOf(Playlist("road", "Road trip", listOf("-5"), coverImageUri = cover.absolutePath))
        val payload = handler.export()

        cover.writeText("changed since")
        handler.restore(payload)

        val restored = File(stored.single().coverImageUri!!)
        assertEquals("backed up", restored.readText())
        assertEquals("changed since", cover.readText())
    }

    @Test
    fun `a custom icon is restored from the backup and a built-in one by its name`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        val icon = File(tempDir.toFile(), "playlist_icon_1.png").apply { writeText("silhouette") }
        stored = listOf(
            Playlist("road", "Road trip", listOf("-5"), coverIconName = icon.absolutePath),
            Playlist("home", "Home", listOf("-5"), coverIconName = "Piano"),
        )
        val payload = handler.export()

        icon.delete()
        handler.restore(payload)

        val restored = stored.associate { it.id to it.coverIconName }
        assertEquals("silhouette", File(restored.getValue("road")!!).readText())
        assertEquals("Piano", restored["home"])
    }

    @Test
    fun `a restore deletes old images no playlist uses and keeps the others`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        fun oldFile(name: String) = File(tempDir.toFile(), name).apply {
            writeText("image")
            setLastModified(BACKUP_TIME)
        }
        val used = oldFile("playlist_icon_used.png")
        val unused = oldFile("playlist_icon_unused.png")
        val unusedCover = oldFile("playlist_cover_unused.jpg")
        val other = oldFile("other.png")
        stored = listOf(Playlist("road", "Road trip", listOf("-5"), coverIconName = used.absolutePath))

        handler.restore(handler.export())

        assertEquals(listOf(true, false, false, true), listOf(used, unused, unusedCover, other).map { it.exists() })
    }

    @Test
    fun `playlists from a version without some fields get their defaults`() = runTest {
        val handler = handler()
        storePlaylistsInMemory()
        handler.restore("""{"playlists": [{"id": "road", "name": "Road trip", "songIds": ["7"]}, {"name": "broken"}]}""")

        val playlist = stored.single()
        assertEquals("road", playlist.id)
        assertEquals("LOCAL", playlist.source)
        assertEquals(listOf("7"), playlist.songIds)
    }

    /**
     * Makes saving the pending file fail, as on a full disk, until [unblockPendingWrites]: a
     * directory that isn't empty sits where it's written before being moved into place.
     */
    private fun blockPendingWrites() {
        File(tempDir.toFile(), PENDING_TEMP_FILE_NAME).apply {
            mkdirs()
            resolve("in-the-way").writeText("")
        }
    }

    private fun unblockPendingWrites() {
        File(tempDir.toFile(), PENDING_TEMP_FILE_NAME).deleteRecursively()
    }

    private companion object {
        const val PENDING_TEMP_FILE_NAME = "pending_restore/playlists.tmp"
        const val BACKUP_TIME = 1_700_000_000_000L
    }
}
