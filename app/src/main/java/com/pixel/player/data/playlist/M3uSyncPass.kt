package com.pixel.player.data.playlist

import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.isSmartPlaylist
import com.pixel.player.data.preferences.M3uSyncConfig
import com.pixel.player.data.preferences.M3uSyncLink
import com.pixel.player.data.preferences.M3uSyncPreferences
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import timber.log.Timber

/**
 * Brings the local playlists and the files of [folder] together once: [M3uSyncPlanner] decides for
 * each pair, this class finds the pairs and carries it out. Stopped halfway, the next pass goes on,
 * since it recognizes files that are written and playlists that are imported already.
 *
 * @param decision What the user chose for a conflict of an earlier pass.
 */
internal class M3uSyncPass(
    private val folder: M3uFolder,
    private val config: M3uSyncConfig,
    private val playlistRepository: PlaylistPreferencesRepository,
    private val musicRepository: MusicRepository,
    private val preferences: M3uSyncPreferences,
    private val decision: M3uConflictDecision? = null,
) {
    private class SyncedFile(val document: M3uDocument, val text: String, val parsed: M3uParseResult) {
        val uri: String get() = document.uri

        /**
         * The id of its playlist. A file from another app gets one from its address, so importing
         * it again finds the playlist made of it before.
         */
        val playlistId: String =
            parsed.playlistId ?: UUID.nameUUIDFromBytes(document.uri.toByteArray()).toString()
        val name: String = playlistNameFromFile(document.name) ?: document.name
        val isFullyMatched: Boolean = parsed.unmatchedEntries.isEmpty()

        /** A backup is what [link] knows under the name the file had before. */
        fun hash(link: M3uSyncLink?): String {
            val knownName = link?.fileName?.takeIf { M3U_BACKUP_MARK in document.name } ?: document.name
            return sha256("$knownName\n$text")
        }
    }

    /** A playlist and the file it would be written to now. */
    private class AppCopy(val playlist: Playlist, val fileName: String, val content: String, val side: M3uAppSide)

    private var songs: List<Song> = emptyList()
    private val songIndex by lazy { M3uSongIndex(songs) }
    private var songsById: Map<String, Song> = emptyMap()
    private var deletedPlaylistIds: Set<String> = emptySet()
    private var files: List<SyncedFile> = emptyList()
    private var unreadableFiles: List<M3uDocument> = emptyList()
    private var filesByMarker: Map<String?, List<SyncedFile>> = emptyMap()

    /** All of them, also those that aren't synced. */
    private val playlists = LinkedHashMap<String, Playlist>()
    private val links = config.links.toMutableMap()
    private val processedPlaylistIds = HashSet<String>()
    private val processedFileUris = HashSet<String>()
    private val unsettledDeletions = HashSet<String>()
    private val conflicts = ArrayList<M3uSyncConflict>()
    private var exported = 0
    private var imported = 0
    private var unchanged = 0
    private var unmatchedEntries = 0

    suspend fun run(): M3uSyncReport {
        playlistRepository.getPlaylistsOnce().associateByTo(playlists, Playlist::id)
        // After the playlists: a deletion is recorded before its playlist goes.
        deletedPlaylistIds = preferences.snapshot().deletedPlaylistIds
        songs = musicRepository.getAllSongsOnce()
        songsById = songs
            .filter { it.path.isNotBlank() || it.contentUriString.isNotBlank() }
            .associateBy(Song::id)
        readFiles()

        config.links.values.forEach { syncLinked(it) }
        playlists.values
            .filter { isSynced(it) && it.id !in processedPlaylistIds }
            .forEach { syncUnlinked(it) }
        files
            .filter { it.uri !in processedFileUris }
            .forEach { syncUnclaimed(it) }

        val isSaved = preferences.replaceLinksIfSelection(
            expectedTreeUri = checkNotNull(config.treeUri),
            expectedRevision = config.revision,
            links = links,
            // A playlist still there may be about to go: its deletion is recorded a moment earlier.
            settledDeletions = deletedPlaylistIds - unsettledDeletions - playlists.keys,
        )
        if (!isSaved) throw IOException("Playlist sync folder changed during reconciliation")
        return M3uSyncReport(
            exported = exported,
            imported = imported,
            unchanged = unchanged,
            conflicts = conflicts.distinctBy(M3uSyncConflict::key),
            unresolvedEntries = unmatchedEntries,
            skippedFiles = unreadableFiles.size,
        )
    }

    private fun readFiles() {
        val unreadable = ArrayList<M3uDocument>()
        files = folder.list().mapNotNull { document ->
            try {
                val text = folder.read(document)
                // A write that never got to the content. Importing it would empty the playlist.
                if (text.isBlank()) throw IOException("The file is empty")
                SyncedFile(document, text, M3uManager.parseContent(text, songIndex))
            } catch (error: Exception) {
                Timber.w(error, "Skipping unreadable M3U document %s", document.name)
                unreadable += document
                null
            }
        }
        unreadableFiles = unreadable
        filesByMarker = files.groupBy { it.parsed.playlistId }
    }

    /**
     * This file, matched for [app]. While songs of the playlist are away, another song with the
     * same file name would take the place of one of them, so only exact locations count.
     */
    private fun SyncedFile.matchedFor(app: AppCopy?): SyncedFile =
        if (app == null || app.side.missingSongIds.isEmpty()) this
        else SyncedFile(document, text, M3uManager.parseContent(text, songIndex, exactOnly = true))

    private suspend fun syncLinked(link: M3uSyncLink) {
        val id = link.playlistId
        val name = playlists[id]?.name ?: playlistNameFromFile(link.fileName) ?: link.fileName
        fun reportLink(reason: M3uConflictReason, files: List<SyncedFile> = emptyList()): Unit =
            report(M3uSyncConflict(id, name, reason), id, files)

        val isUnreadable = unreadableFiles.any { file ->
            file.uri == link.documentUri || file.name.equals(link.fileName, ignoreCase = true)
        }
        if (isUnreadable) return reportLink(M3uConflictReason.UNREADABLE_FILE)
        val fileAtAddress = files.find { it.uri == link.documentUri }
        if (fileAtAddress != null && fileAtAddress.uri in processedFileUris) {
            return reportLink(M3uConflictReason.DUPLICATE_FILES)
        }
        // The marker finds a file whose provider changed its address.
        val markedFiles = filesByMarker[id].orEmpty().filterNot { it.uri in processedFileUris }
        val linkedFile = fileAtAddress?.takeIf { it.parsed.playlistId == null || it.parsed.playlistId == id }
        if (linkedFile == null && markedFiles.size > 1) {
            return reportLink(M3uConflictReason.DUPLICATE_FILES, markedFiles)
        }
        val foundFile = linkedFile ?: markedFiles.singleOrNull()

        val playlist = playlists[id]?.takeIf(::isSynced)
        if (playlist == null && id in playlists && foundFile != null) {
            return reportLink(M3uConflictReason.ID_IN_USE, listOf(foundFile))
        }
        val app = playlist?.let(::appCopy)
        val file = foundFile?.matchedFor(app)
        val step = M3uSyncPlanner.decide(
            app = app?.side,
            file = file?.side(app, link),
            checkpoint = link.checkpoint,
            leftOutSongIds = link.leftOutSongIds,
            isDeletedInApp = id in deletedPlaylistIds,
        )
        // A backup is all that an interrupted write left: write the file again.
        val isBackup = file != null && M3U_BACKUP_MARK in file.document.name
        val needsRewrite = isBackup && step == M3uSyncStep.Keep && app != null &&
            link.leftOutSongIds.containsAll(app.side.missingSongIds)
        carryOut(if (needsRewrite) M3uSyncStep.Export else step, id, name, id, app, file, link)
    }

    /** Playlists that are new, or whose link got lost. */
    private suspend fun syncUnlinked(playlist: Playlist) {
        val id = playlist.id
        val app = appCopy(playlist)
        if (unreadableFiles.any { it.name.equals(app.fileName, ignoreCase = true) }) {
            return report(M3uSyncConflict(id, playlist.name, M3uConflictReason.UNREADABLE_FILE), id)
        }
        val candidates = (filesByMarker[id] ?: files.filter { it.playlistId == id })
            .filterNot { it.uri in processedFileUris }
        if (candidates.size > 1) {
            return report(M3uSyncConflict(id, playlist.name, M3uConflictReason.DUPLICATE_FILES), id, candidates)
        }
        val file = candidates.singleOrNull()?.matchedFor(app)
        val step = if (file != null && file.isFullyMatched && file.parsed.songIds == playlist.songIds) {
            M3uSyncStep.Keep
        } else {
            M3uSyncPlanner.decide(app.side, file?.side(app, link = null), checkpoint = null)
        }
        carryOut(step, id, playlist.name, id, app, file, link = null)
    }

    /** Files that no playlist in the app belongs to yet. */
    private suspend fun syncUnclaimed(file: SyncedFile) {
        val markerId = file.parsed.playlistId
        val markedPlaylist = playlists[markerId]
        if (markedPlaylist != null) {
            val reason = if (isSynced(markedPlaylist)) M3uConflictReason.DUPLICATE_FILES else M3uConflictReason.ID_IN_USE
            return report(M3uSyncConflict(file.uri, markedPlaylist.name, reason), markerId, listOf(file))
        }
        val step = M3uSyncPlanner.decide(
            app = null,
            file = file.side(app = null, link = null),
            checkpoint = null,
            isDeletedInApp = markerId in deletedPlaylistIds,
        )
        carryOut(step, file.uri, file.name, file.playlistId, app = null, file, link = null)
    }

    private suspend fun carryOut(
        step: M3uSyncStep,
        conflictKey: String,
        name: String,
        playlistId: String,
        app: AppCopy?,
        file: SyncedFile?,
        link: M3uSyncLink?,
    ) {
        when (step) {
            M3uSyncStep.Keep -> keep(checkNotNull(app), checkNotNull(file), link)
            M3uSyncStep.Export -> exportPlaylist(checkNotNull(app), file)
            M3uSyncStep.Import -> importFile(checkNotNull(file), app, link, conflictKey)
            M3uSyncStep.RemoveFile -> removeFile(checkNotNull(file), playlistId)
            M3uSyncStep.Forget -> links -= playlistId
            is M3uSyncStep.Conflict -> {
                val conflict = conflict(conflictKey, name, step.reason, app, file)
                val choice = decision
                    ?.takeIf { it.choice in conflict.choices && conflict.isCoveredBy(it.conflict) }
                    ?.choice
                when (choice) {
                    null -> report(conflict, playlistId, listOfNotNull(file))
                    M3uConflictChoice.WRITE_FILE -> exportPlaylist(checkNotNull(app), file)
                    M3uConflictChoice.READ_FILE -> importFile(checkNotNull(file), app, link, conflictKey)
                    M3uConflictChoice.REMOVE_MISSING_SONGS -> removeMissingSongs(checkNotNull(app), file)
                    M3uConflictChoice.REMOVE_FILE -> removeFile(checkNotNull(file), playlistId)
                    M3uConflictChoice.DELETE_PLAYLIST -> {
                        playlistRepository.deletePlaylist(playlistId)
                        playlists -= playlistId
                        links -= playlistId
                    }
                }
            }
        }
    }

    private fun conflict(
        key: String,
        name: String,
        reason: M3uConflictReason,
        app: AppCopy?,
        file: SyncedFile?,
    ): M3uSyncConflict {
        // Reading a file none of whose entries match would only empty the playlist.
        val readFile = M3uConflictChoice.READ_FILE.takeIf {
            file != null && (file.isFullyMatched || file.parsed.songIds.isNotEmpty())
        }
        return M3uSyncConflict(
            key = key,
            name = name,
            reason = reason,
            choices = when (reason) {
                M3uConflictReason.BOTH_CHANGED, M3uConflictReason.UNMATCHED_ENTRIES ->
                    listOfNotNull(M3uConflictChoice.WRITE_FILE.takeIf { app != null }, readFile)
                M3uConflictReason.MISSING_SONGS ->
                    listOf(M3uConflictChoice.WRITE_FILE, M3uConflictChoice.REMOVE_MISSING_SONGS)
                M3uConflictReason.FILE_DELETED ->
                    listOf(M3uConflictChoice.WRITE_FILE, M3uConflictChoice.DELETE_PLAYLIST)
                M3uConflictReason.PLAYLIST_DELETED ->
                    listOfNotNull(readFile, M3uConflictChoice.REMOVE_FILE)
                M3uConflictReason.DUPLICATE_FILES,
                M3uConflictReason.ID_IN_USE,
                M3uConflictReason.UNREADABLE_FILE -> emptyList()
            },
            missingSongIds = app?.side?.missingSongIds.orEmpty(),
            unmatchedEntries = file?.parsed?.unmatchedEntries.orEmpty(),
        )
    }

    private fun report(conflict: M3uSyncConflict, playlistId: String?, files: List<SyncedFile> = emptyList()) {
        conflicts += conflict
        if (playlistId != null) {
            processedPlaylistIds += playlistId
            if (playlistId in deletedPlaylistIds && playlistId !in playlists) unsettledDeletions += playlistId
        }
        files.forEach(::markProcessed)
    }

    private fun keep(app: AppCopy, file: SyncedFile, link: M3uSyncLink?) {
        val lacksSongs = !link?.leftOutSongIds.orEmpty().containsAll(app.side.missingSongIds)
        links[app.playlist.id] = if (link != null && lacksSongs) {
            // What to compare with stays the state from before the songs went away.
            link.copy(documentUri = file.uri)
        } else {
            linkTo(app, file.document, file.hash(link))
        }
        processedPlaylistIds += app.playlist.id
        markProcessed(file)
        unchanged++
    }

    private fun exportPlaylist(app: AppCopy, file: SyncedFile?) {
        val written = folder.write(file?.document, app.fileName, app.content)
        links[app.playlist.id] = linkTo(app, written, sha256("${written.name}\n${app.content}"))
        processedPlaylistIds += app.playlist.id
        processedFileUris += written.uri
        file?.let(::markProcessed)
        exported++
    }

    private suspend fun importFile(file: SyncedFile, app: AppCopy?, link: M3uSyncLink?, conflictKey: String) {
        val playlist = if (app == null) {
            val takenIds = playlistRepository.getPlaylistRowsOnce().mapTo(HashSet()) { it.id }
            val knownId = link?.playlistId ?: file.parsed.playlistId
            if (knownId != null && knownId in takenIds) {
                return report(M3uSyncConflict(conflictKey, file.name, M3uConflictReason.ID_IN_USE), knownId, listOf(file))
            }
            playlistRepository.createPlaylist(
                name = file.name,
                songIds = file.parsed.songIds,
                customId = knownId ?: file.playlistId.takeIf { it !in takenIds },
                source = LOCAL_SOURCE,
            )
        } else {
            // File names can't hold every playlist name, so only a renamed file renames the playlist.
            val isRenamed = file.name != playlistNameFromFile(link?.fileName ?: app.fileName)
            // Entries that match no song may well be the songs that are away. They stay.
            val keptSongIds = if (file.isFullyMatched) {
                app.side.missingSongIds intersect link?.leftOutSongIds.orEmpty()
            } else {
                app.side.missingSongIds
            }
            val edit = playlistRepository.editPlaylist(app.playlist.id) { stored ->
                // Changed in the app since this sync read it: importing would undo that.
                if (stored.name != app.playlist.name || stored.songIds != app.playlist.songIds) return@editPlaylist null
                stored.copy(
                    name = if (isRenamed) file.name else stored.name,
                    songIds = withKeptSongs(file.parsed.songIds, stored.songIds, keptSongIds),
                )
            }
            if (edit == null) {
                val conflict = conflict(conflictKey, app.playlist.name, M3uConflictReason.BOTH_CHANGED, app, file)
                return report(conflict, app.playlist.id, listOf(file))
            }
            edit.after
        }
        playlists[playlist.id] = playlist
        links[playlist.id] = linkTo(appCopy(playlist), file.document, file.hash(link = null))
        processedPlaylistIds += playlist.id
        markProcessed(file)
        imported++
    }

    private suspend fun removeMissingSongs(app: AppCopy, file: SyncedFile?) {
        processedPlaylistIds += app.playlist.id
        val edit = playlistRepository.editPlaylist(app.playlist.id) { stored ->
            stored.copy(songIds = stored.songIds.filterNot { it in app.side.missingSongIds })
        } ?: return
        playlists[edit.after.id] = edit.after
        exportPlaylist(appCopy(edit.after), file)
    }

    private fun removeFile(file: SyncedFile, playlistId: String) {
        folder.setAside(file.document)
        links -= playlistId
        markProcessed(file)
        exported++
    }

    private fun markProcessed(file: SyncedFile) {
        if (processedFileUris.add(file.uri)) unmatchedEntries += file.parsed.unmatchedEntries.size
    }

    private fun linkTo(app: AppCopy, document: M3uDocument, fileHash: String) = M3uSyncLink(
        playlistId = app.playlist.id,
        documentUri = document.uri,
        fileName = document.name,
        checkpoint = M3uSyncCheckpoint(app.side.contentHash, fileHash, app.side.playlistHash),
        leftOutSongIds = app.side.missingSongIds,
    )

    private fun SyncedFile.side(app: AppCopy?, link: M3uSyncLink?) = M3uFileSide(
        hash = hash(link),
        isFullyMatched = isFullyMatched,
        saysTheSame = app != null && isFullyMatched && parsed.songIds == app.playlist.songIds &&
            name == playlistNameFromFile(app.fileName),
    )

    private fun appCopy(playlist: Playlist): AppCopy {
        val (available, missing) = playlist.songIds.partition(songsById::containsKey)
        val fileName = m3uFileName(playlist.name)
        val content = M3uManager.generateContent(playlist, available.map(songsById::getValue))
        return AppCopy(
            playlist = playlist,
            fileName = fileName,
            content = content,
            side = M3uAppSide(
                contentHash = sha256("$fileName\n$content"),
                playlistHash = sha256("$fileName\n${playlist.songIds.joinToString("\n")}"),
                missingSongIds = missing.toSet(),
            ),
        )
    }

    private fun isSynced(playlist: Playlist): Boolean =
        !playlist.isQueueGenerated && !playlist.isSmartPlaylist && playlist.source == LOCAL_SOURCE

    private companion object {
        const val LOCAL_SOURCE = "LOCAL"
        val FORBIDDEN_IN_FILE_NAMES = Regex("[\\u0000-\\u001F\\\\/:*?\"<>|]")

        fun m3uFileName(playlistName: String): String {
            val stem = playlistName
                .replace(FORBIDDEN_IN_FILE_NAMES, "_")
                .trim(' ', '.')
                .take(120)
                .ifBlank { "Playlist" }
            return "$stem.m3u8"
        }

        fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
    }
}

/** [songIds] with the [keptIds] of [storedIds] added, each behind the song it follows there. */
private fun withKeptSongs(songIds: List<String>, storedIds: List<String>, keptIds: Set<String>): List<String> {
    if (keptIds.isEmpty()) return songIds
    val result = songIds.toMutableList()
    var next = 0
    for (id in storedIds) {
        if (id in keptIds) {
            result.add(next, id)
            next++
        } else {
            val position = result.indexOf(id)
            if (position >= 0) next = position + 1
        }
    }
    return result
}
