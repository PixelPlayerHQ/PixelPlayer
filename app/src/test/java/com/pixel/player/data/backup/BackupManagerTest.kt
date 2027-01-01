package com.pixel.player.data.backup

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.pixel.player.R
import com.pixel.player.data.backup.format.BackupArchiver
import com.pixel.player.data.backup.format.BackupEncryptedException
import com.pixel.player.data.backup.format.BackupFormatDetector
import com.pixel.player.data.backup.format.BackupReader
import com.pixel.player.data.backup.format.BackupWriter
import com.pixel.player.data.backup.format.BackupWrongPassphraseException
import com.pixel.player.data.backup.format.LegacyPayloadAdapter
import com.pixel.player.data.backup.format.UnpackedBackup
import com.pixel.player.data.backup.history.BackupHistoryRepository
import com.pixel.player.data.backup.model.BackupHistoryEntry
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupModuleInfo
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.RestoreIssue
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.data.backup.model.RestoreResult
import com.pixel.player.data.backup.module.BackupModuleHandler
import com.pixel.player.data.backup.module.BackupSongMetadata
import com.pixel.player.data.backup.module.BackupSongResolver
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.backup.restore.PendingRestores
import com.pixel.player.data.backup.restore.RestoreExecutor
import com.pixel.player.data.backup.restore.RestorePlanner
import com.pixel.player.data.backup.restore.TransferredLibrary
import com.pixel.player.data.backup.validation.BackupFileValidator
import com.pixel.player.data.backup.validation.ContentSanitizer
import com.pixel.player.data.backup.validation.ManifestValidator
import com.pixel.player.data.backup.validation.ModuleSchemaValidator
import com.pixel.player.data.backup.validation.ValidationPipeline
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.library.YouTubeSongsBackup
import com.pixel.player.utils.UserTextException
import com.pixel.player.utils.userText
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.io.Reader
import java.io.Writer
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/**
 * Saves backups to files and opens them again. The archive code is all real; what is replaced is
 * the document provider and, behind the sections, the app's data.
 */
class BackupManagerTest {

    @TempDir
    lateinit var tempDir: File

    private val gson: Gson = GsonBuilder().disableHtmlEscaping().serializeNulls().create()

    private val files = LinkedHashMap<String, File>()

    /** How the provider opens a document in the mode that is meant to replace its content. */
    private var openTruncating: (File) -> OutputStream = { FileOutputStream(it) }
    private val lastingAccess = mutableSetOf<String>()

    private val resolver = mockk<ContentResolver>(relaxed = true).also { resolver ->
        every { resolver.openInputStream(any()) } answers {
            firstArg<Uri>().file.takeIf { it.exists() }?.inputStream() ?: throw FileNotFoundException()
        }
        every { resolver.openOutputStream(any(), "wt") } answers { openTruncating(firstArg<Uri>().file) }
        every { resolver.openOutputStream(any(), "w") } answers { FileOutputStream(rewriting(firstArg<Uri>().file).fd) }
        every { resolver.takePersistableUriPermission(any(), Intent.FLAG_GRANT_READ_URI_PERMISSION) } answers {
            lastingAccess += firstArg<Uri>().toString()
        }
        every { resolver.releasePersistableUriPermission(any(), any()) } answers {
            lastingAccess -= firstArg<Uri>().toString()
        }
    }
    private val context = mockk<Context>(relaxed = true).also {
        every { it.contentResolver } returns resolver
        every { it.cacheDir } answers { File(tempDir, "cache") }
        every { it.filesDir } answers { File(tempDir, "files") }
    }
    private val pendingStore = PendingRestoreStore(context)

    /** The JSON the app data behind each section exports, and what a restore wrote back. */
    private val sections = linkedMapOf<BackupSection, String>()
    private val songIds = mutableSetOf<String>()
    private val restored = linkedMapOf<BackupSection, String>()
    private var restoredSongs: Map<*, *>? = null
    private val restoredWaiting = mutableMapOf<String, String>()

    private inner class Section(override val section: BackupSection) : BackupModuleHandler {
        override suspend fun export(out: Writer) = out.write(sections.getValue(section))
        override suspend fun songIds(): Set<String> = songIds
        override suspend fun snapshot(out: Writer) = error("Not used")
        override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) = error("Not used")
        override suspend fun rollback(snapshot: Reader) = error("Not used")
    }

    private val restoreExecutor = mockk<RestoreExecutor>().also { executor ->
        coEvery { executor.execute(any(), any(), any()) } answers {
            val backup = firstArg<UnpackedBackup>()
            secondArg<RestorePlan>().selectedModules.forEach { section ->
                restored[section] = backup.payload(section.key).readText()
                backup.manifest.waitingModules(section).keys.associateWithTo(restoredWaiting) { backup.payload(it).readText() }
            }
            restoredSongs = backup.payload(BackupManifest.SONG_METADATA_KEY).takeIf { it.exists() }
                ?.let { gson.fromJson(it.readText(), Map::class.java) }
            RestoreResult.Success
        }
    }
    private val songResolver = mockk<BackupSongResolver>().also { songs ->
        coEvery { songs.metadataFor(any()) } answers {
            firstArg<Collection<String>>().associateWith { BackupSongMetadata("Song $it", "Artist", "Album", 1_000) }
        }
    }

    private val history = mutableListOf<BackupHistoryEntry>()
    private val historyRepository = mockk<BackupHistoryRepository>().also { repository ->
        coEvery { repository.addEntry(any()) } answers {
            history.add(0, firstArg())
            history.drop(MAX_RECENT).also { history.removeAll(it) }
        }
    }

    private val youTubeSongs = mockk<YouTubeSongsBackup> { coEvery { hasSongs() } returns false }

    private val manager = run {
        val detector = BackupFormatDetector()
        val writer = BackupWriter(context, gson)
        val reader = BackupReader(context, gson, detector, LegacyPayloadAdapter())
        val validation = ValidationPipeline(
            BackupFileValidator(context, detector), ManifestValidator(), ModuleSchemaValidator(ContentSanitizer())
        )
        val handlers = BackupSection.entries.associateWith { Section(it) }
        BackupManager(
            context = context,
            archiver = BackupArchiver(
                context, writer, reader, validation, songResolver, handlers, pendingStore,
                PendingRestores(pendingStore, handlers, mockk(), { mockk() }, CoroutineScope(Job())),
                youTubeSongs, gson
            ),
            backupWriter = writer,
            backupReader = reader,
            restorePlanner = RestorePlanner(),
            restoreExecutor = restoreExecutor,
            validationPipeline = validation,
            backupHistoryRepository = historyRepository,
            transferredLibrary = mockk<TransferredLibrary>(relaxed = true)
        )
    }

    @BeforeEach
    fun mockAndroid() {
        mockkStatic(Uri::class, DocumentsContract::class, DocumentFile::class)
        every { Uri.parse(any()) } answers { uriOf(firstArg()) }
        every { DocumentsContract.deleteDocument(any(), any()) } answers { secondArg<Uri>().file.delete() }
        every { DocumentFile.fromSingleUri(any(), any()) } answers {
            val file = secondArg<Uri>().file
            mockk<DocumentFile> {
                every { name } returns file.name
                every { length() } returns file.length()
            }
        }
    }

    @AfterEach
    fun unmockAndroid() = unmockkAll()

    private val Uri.file: File get() = files.getValue(toString())

    private fun uriOf(address: String): Uri = mockk { every { this@mockk.toString() } returns address }

    /** A document as the system's file picker creates it, holding [content]. */
    private fun document(name: String, content: ByteArray = ByteArray(0)): Uri {
        val address = "content://documents/$name"
        files[address] = File(tempDir, name).apply { writeBytes(content) }
        return uriOf(address)
    }

    /** Opens [file] for writing from its start, leaving what is there until it is written over. */
    private fun rewriting(file: File) = RandomAccessFile(file, "rw")

    private suspend fun export(uri: Uri, passphrase: String? = null): Result<Unit> =
        manager.export(uri, sections.keys.toSet(), passphrase) { }

    private suspend fun restore(uri: Uri, passphrase: String? = null): RestorePlan {
        restored.clear()
        val plan = manager.inspectBackup(uri, passphrase).getOrThrow()
        assertEquals(RestoreResult.Success, manager.restore(plan) { })
        return plan
    }

    private fun messageOf(result: Result<*>) = (result.exceptionOrNull() as UserTextException).text

    private fun assertCacheIsEmpty() =
        assertEquals(emptyList<File>(), File(tempDir, "cache").walk().filter { it.isFile }.toList())

    @Test
    fun `a backup comes back as it was, also with a section over 16 MB`() = runTest {
        // Random text, as compressible as lyrics: a backup of zeros would be refused as a zip bomb.
        val random = Random(1)
        val bigLyrics = buildString {
            append('[')
            repeat(450) { index ->
                if (index > 0) append(',')
                append("""{"songId":$index,"content":"<00:01.00> """)
                repeat(3_000) { append(random.nextInt(100_000_000, 999_999_999)).append(" <b> ") }
                append("\"}")
            }
            append(']')
        }
        assertTrue(bigLyrics.length > 16 * 1024 * 1024)
        sections[BackupSection.LYRICS] = bigLyrics
        sections[BackupSection.FAVORITES] = """[{"songId":7,"timestamp":5},{"songId":-9000000000042,"timestamp":6}]"""
        songIds += "7"

        for (passphrase in listOf(null, "secret")) {
            val backup = document("backup.pxpl")
            export(backup, passphrase).getOrThrow()
            val plan = restore(backup, passphrase)

            assertEquals(sections.keys, restored.keys)
            sections.forEach { (section, json) -> assertTrue(json == restored[section], "$section differs") }
            assertEquals(setOf("7"), restoredSongs?.keys)
            assertEquals(2, plan.moduleDetails.getValue(BackupSection.FAVORITES).entryCount)
            assertEquals(emptyList<RestoreIssue>(), plan.warnings)
            assertCacheIsEmpty()
        }
    }

    @Test
    fun `only the songs of YouTube Music that the chosen sections name go along`() = runTest {
        val liked = YouTubeIds.songId("dQw4w9WgXcQ")
        val played = YouTubeIds.songId("aaaaaaaaaaa")
        sections[BackupSection.FAVORITES] = """[{"songId":$liked,"timestamp":5}]"""
        var written: Set<Long>? = null
        coEvery { youTubeSongs.hasSongs() } returns true
        coEvery { youTubeSongs.write(any(), any(), any()) } answers {
            written = firstArg<Set<Long>>().toSet()
            assertEquals(sections.keys, secondArg<Set<BackupSection>>())
            thirdArg<Writer>().write("[]")
        }

        export(document("likes.pxpl")).getOrThrow()
        assertEquals(setOf(liked), written)

        sections[BackupSection.PLAYBACK_HISTORY] = """[{"songId":"$played"}]"""
        export(document("both.pxpl")).getOrThrow()
        assertEquals(setOf(liked, played), written)
    }

    @Test
    fun `records still waiting for their songs go along with their section`() = runTest {
        sections[BackupSection.FAVORITES] = "[]"
        val waiting = """{"songs":{},"rows":[{"songId":7}]}"""
        // Those of a section that isn't backed up stay out of it.
        for (section in listOf(BackupSection.FAVORITES, BackupSection.LYRICS)) {
            pendingStore.replace(section) { out -> out.write(waiting); true }
        }
        val backup = document("backup.pxpl")
        export(backup).getOrThrow()

        val plan = restore(backup)

        assertEquals(mapOf("favorites_waiting_0" to waiting), restoredWaiting)
        assertEquals(setOf(BackupSection.FAVORITES), plan.availableModules)
        assertEquals(emptyList<RestoreIssue>(), plan.warnings)
        assertEquals(setOf(BackupSection.FAVORITES.key), history.first().modules)
    }

    @Test
    fun `an encrypted backup replaces a longer file on a provider that can't truncate`() = runTest {
        sections[BackupSection.FAVORITES] = """[{"songId":7}]"""
        openTruncating = { throw FileNotFoundException("Unsupported mode: wt") }
        val backup = document("backup.pxpl", Random(1).nextBytes(100_000))

        export(backup, "secret").getOrThrow()
        restore(backup, "secret")

        assertEquals(sections.toMap(), restored.toMap())
    }

    @Test
    fun `a file the provider did not store as written is not called a backup`() = runTest {
        sections[BackupSection.FAVORITES] = """[{"songId":7}]"""
        // Claims to truncate, but keeps the end of the old file.
        openTruncating = { file ->
            val target = rewriting(file)
            object : OutputStream() {
                override fun write(b: Int) = target.write(b)
                override fun close() = target.close()
            }
        }
        val backup = document("backup.pxpl", Random(1).nextBytes(100_000))

        assertEquals(userText(R.string.backup_error_write), messageOf(export(backup)))
    }

    @Test
    fun `data that could not be restored fails the export and leaves the old backup alone`() = runTest {
        sections[BackupSection.FAVORITES] = """{"songId":7}"""
        val oldContent = "the last good backup".toByteArray()
        val oldBackup = document("old.pxpl", oldContent)
        val newBackup = document("new.pxpl")

        assertTrue(export(oldBackup).isFailure)
        assertTrue(export(newBackup).isFailure)

        assertArrayEquals(oldContent, oldBackup.file.readBytes())
        assertFalse(newBackup.file.exists(), "the empty file the picker created stays behind")
        assertCacheIsEmpty()
    }

    @Test
    fun `an encrypted backup opens only with its password`() = runTest {
        sections[BackupSection.FAVORITES] = """[{"songId":7}]"""
        val backup = document("backup.pxpl")
        export(backup, "secret").getOrThrow()

        assertInstanceOf(BackupEncryptedException::class.java, manager.inspectBackup(backup).exceptionOrNull())
        assertInstanceOf(
            BackupWrongPassphraseException::class.java, manager.inspectBackup(backup, "Secret").exceptionOrNull()
        )
        assertCacheIsEmpty()
    }

    @Test
    fun `a backup that lost its end is reported as damaged`() = runTest {
        sections[BackupSection.FAVORITES] = """[{"songId":7}]"""
        val whole = document("whole.pxpl")
        export(whole).getOrThrow()
        val bytes = whole.file.readBytes()

        val cut = document("cut.pxpl", bytes.copyOf(bytes.size / 2))

        assertEquals(userText(R.string.backup_error_damaged), messageOf(manager.inspectBackup(cut)))
    }

    @Test
    fun `a backup from 1_0_0 still opens`() = runTest {
        // The manifest came first, and nothing described the songs.
        val favorites = """[{"songId":7}]""".toByteArray()
        val backup = document("backup.pxpl", archive(mapOf("favorites" to favorites)))

        restore(backup)

        assertEquals(mapOf(BackupSection.FAVORITES to """[{"songId":7}]"""), restored.toMap())
        assertEquals(null, restoredSongs)
    }

    @Test
    fun `backups of PixelPlayerOSS still open`() = runTest {
        val json = """
            {"formatVersion": 2, "exportedAtEpochMs": 1710000000000, "availableSections": ["favorites"],
             "favorites": [{"song_id": 101, "is_favorite": true}]}
        """.trimIndent().toByteArray()
        val magicAndGzip = ByteArrayOutputStream().also { out ->
            out.write(BackupFormatDetector.PXPL_MAGIC)
            GZIPOutputStream(out).use { it.write(json) }
        }.toByteArray()

        for (content in listOf(json, magicAndGzip)) {
            restore(document("backup.pxpl", content))

            assertEquals(mapOf(BackupSection.FAVORITES to """[{"song_id":101,"is_favorite":true}]"""), restored.toMap())
        }
    }

    @Test
    fun `problems that do not stop a restore are listed in its plan`() = runTest {
        val backup = document(
            "backup.zip", archive(mapOf("engagement_stats" to """[{"playCount":1}]""".toByteArray()))
        )

        assertEquals(
            listOf(
                RestoreIssue(userText(R.string.backup_warning_extension)),
                RestoreIssue(
                    userText(R.string.backup_warning_invalid_entries), BackupSection.ENGAGEMENT_STATS, entryCount = 1
                )
            ),
            manager.inspectBackup(backup).getOrThrow().warnings
        )
    }

    @Test
    fun `recent backups stay readable for as long as they are listed`() = runTest {
        sections[BackupSection.FAVORITES] = """[{"songId":7}]"""
        val names = (1..MAX_RECENT + 1).map { "backup$it.pxpl" }

        names.forEach { export(document(it)).getOrThrow() }

        assertEquals(names.drop(1).reversed(), history.map { it.displayName })
        assertEquals(setOf(BackupSection.FAVORITES.key), history.first().modules)
        assertEquals(names.drop(1).map { "content://documents/$it" }.toSet(), lastingAccess.toSet())
    }

    /** An archive with its manifest first. */
    private fun archive(modules: Map<String, ByteArray>): ByteArray {
        val manifest = BackupManifest(
            schemaVersion = 3,
            createdAt = 1_750_000_000_000,
            modules = modules.mapValues { (_, json) ->
                val hash = MessageDigest.getInstance("SHA-256").digest(json).joinToString("") { "%02x".format(it) }
                BackupModuleInfo(checksum = "sha256:$hash", entryCount = 1, sizeBytes = json.size.toLong())
            }
        )
        val bytes = ByteArrayOutputStream()
        bytes.write(BackupFormatDetector.PXPL_MAGIC)
        ZipOutputStream(bytes).use { zip ->
            val entries = mapOf(BackupManifest.MANIFEST_FILENAME to gson.toJson(manifest).toByteArray()) +
                modules.mapKeys { (key, _) -> "$key.json" }
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
        }
        return bytes.toByteArray()
    }

    private companion object {
        const val MAX_RECENT = 2
    }
}
