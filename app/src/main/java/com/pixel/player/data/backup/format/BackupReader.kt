package com.pixel.player.data.backup.format

import android.content.Context
import android.net.Uri
import com.google.gson.Gson
import com.pixel.player.R
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.Severity
import com.pixel.player.data.backup.model.ValidationError
import com.pixel.player.data.backup.model.toException
import com.pixel.player.di.BackupGson
import com.pixel.player.utils.UserTextException
import com.pixel.player.utils.userText
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import javax.crypto.AEADBadTagException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Unpacks a backup file of any format into plain files, once, so nothing after it has to know the
 * format or read the original again.
 */
@Singleton
class BackupReader @Inject constructor(
    @ApplicationContext private val context: Context,
    @BackupGson private val gson: Gson,
    private val formatDetector: BackupFormatDetector,
    private val legacyAdapter: LegacyPayloadAdapter
) {
    companion object {
        const val MAX_MANIFEST_BYTES = 512 * 1024

        /**
         * Limit for one unpacked section. Sections are streamed to and from the database, so this
         * bounds disk use and time rather than memory.
         */
        const val MAX_MODULE_PAYLOAD_BYTES = 128 * 1024 * 1024
        const val MAX_BACKUP_SIZE_BYTES = 200L * 1024 * 1024
        const val MAX_LEGACY_BACKUP_BYTES = 32 * 1024 * 1024
        private const val MAX_TOTAL_UNPACKED_BYTES = 512L * 1024 * 1024
        private const val MAX_ZIP_RATIO = 100

        /** Up to this size any compression ratio is harmless. */
        private const val RATIO_CHECK_MIN_BYTES = 16L * 1024 * 1024

        private val MODULE_ENTRY_NAME = Regex("([a-z0-9_]{1,50})\\.json")
    }

    /**
     * Unpacks the backup at [uri] into [directory], which is emptied first.
     *
     * @throws BackupEncryptedException when it is encrypted and there is no [passphrase].
     * @throws BackupWrongPassphraseException when [passphrase] doesn't open it.
     */
    fun unpack(uri: Uri, passphrase: String?, directory: File): UnpackedBackup {
        directory.deleteRecursively()
        if (!directory.mkdirs()) throw IOException("Could not create $directory")

        val format = open(uri).use { formatDetector.detect(formatDetector.readHeader(it)) }
        return open(uri).use { raw ->
            when (format) {
                BackupFormatDetector.Format.PXPL_V4_ENCRYPTED -> {
                    if (passphrase == null) throw BackupEncryptedException()
                    unpackEncrypted(raw, passphrase, directory)
                }
                BackupFormatDetector.Format.PXPL_V3_ZIP -> {
                    skipFully(raw, BackupFormatDetector.PXPL_MAGIC_SIZE)
                    unpackZip(raw, directory)
                }
                BackupFormatDetector.Format.PXPL_V2_GZIP,
                BackupFormatDetector.Format.LEGACY_GZIP,
                BackupFormatDetector.Format.LEGACY_RAW -> unpackLegacy(raw, format, directory)
                BackupFormatDetector.Format.UNKNOWN ->
                    throw ValidationError("FORMAT_UNKNOWN", "Unrecognized backup file format").toException()
            }
        }
    }

    /** Unpacks a plain archive written by [BackupWriter.pack]. */
    fun unpack(archive: File, directory: File): UnpackedBackup {
        directory.deleteRecursively()
        if (!directory.mkdirs()) throw IOException("Could not create $directory")
        return archive.inputStream().buffered().use { raw ->
            skipFully(raw, BackupFormatDetector.PXPL_MAGIC_SIZE)
            unpackZip(raw, directory)
        }
    }

    private fun open(uri: Uri): InputStream =
        context.contentResolver.openInputStream(uri)?.buffered()
            ?: throw UserTextException(userText(R.string.backup_error_unreadable), "Unable to open backup file")

    /**
     * The archive is decrypted to a file first: GCM only proves the passphrase and the content right
     * once all of it was read, and nothing may be parsed before that.
     */
    private fun unpackEncrypted(raw: InputStream, passphrase: String, directory: File): UnpackedBackup {
        val decrypted = File(directory, "decrypted.zip")
        try {
            skipFully(raw, BackupFormatDetector.PXPL_MAGIC_SIZE)
            BackupCrypto.decryptingStream(raw, passphrase).use { input ->
                decrypted.outputStream().use { output ->
                    copyLimited(input, MAX_BACKUP_SIZE_BYTES, onRead = output::write, onTooLarge = ::tooLarge)
                }
            }
            return decrypted.inputStream().buffered().use { unpackZip(it, directory) }
        } catch (e: Exception) {
            if (e is AEADBadTagException || e.cause is AEADBadTagException) throw BackupWrongPassphraseException()
            throw e
        } finally {
            decrypted.delete()
        }
    }

    private fun unpackZip(raw: InputStream, directory: File): UnpackedBackup {
        val packed = CountingInputStream(raw)
        val warnings = mutableListOf<ValidationError>()
        val oversized = mutableSetOf<String>()
        var manifestJson: String? = null
        var unpackedBytes = 0L

        fun checkTotals(read: Int) {
            unpackedBytes += read
            if (packed.count > MAX_BACKUP_SIZE_BYTES || unpackedBytes > MAX_TOTAL_UNPACKED_BYTES) tooLarge()
            if (unpackedBytes > RATIO_CHECK_MIN_BYTES && unpackedBytes > packed.count * MAX_ZIP_RATIO) {
                throw ValidationError("ZIP_BOMB", "Backup file has suspicious compression ratio.").toException()
            }
        }

        ZipInputStream(packed).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                // Backup archives are flat, so only a hand-made one has a path in an entry name.
                if (name.contains("..") || name.contains('/') || name.contains('\\')) {
                    throw ValidationError("ZIP_PATH_TRAVERSAL", "Suspicious zip entry path: $name").toException()
                }
                val moduleKey = MODULE_ENTRY_NAME.matchEntire(name)?.groupValues?.get(1)
                when {
                    name == BackupManifest.MANIFEST_FILENAME -> {
                        val bytes = ByteArrayOutputStream()
                        copyLimited(
                            zip, MAX_MANIFEST_BYTES.toLong(),
                            onRead = { buffer, offset, count -> bytes.write(buffer, offset, count); checkTotals(count) },
                            onTooLarge = ::tooLarge
                        )
                        manifestJson = manifestJson ?: bytes.toString("UTF-8")
                    }
                    moduleKey != null && !UnpackedBackup.payloadFile(directory, moduleKey).exists() -> {
                        val target = UnpackedBackup.payloadFile(directory, moduleKey)
                        target.outputStream().use { output ->
                            copyLimited(
                                zip, MAX_MODULE_PAYLOAD_BYTES.toLong(),
                                onRead = { buffer, offset, count -> output.write(buffer, offset, count); checkTotals(count) },
                                onTooLarge = { oversized += moduleKey }
                            )
                        }
                        if (moduleKey in oversized) {
                            target.delete()
                            // The rest of the entry still counts towards the limits.
                            copyLimited(zip, Long.MAX_VALUE, { _, _, count -> checkTotals(count) }, ::tooLarge)
                        }
                    }
                    else -> {
                        warnings += ValidationError(
                            "ZIP_UNEXPECTED_ENTRY", "Unexpected file in backup: $name", severity = Severity.WARNING
                        )
                        copyLimited(zip, Long.MAX_VALUE, { _, _, count -> checkTotals(count) }, ::tooLarge)
                    }
                }
                zip.closeEntry()
            }
        }

        val manifest = manifestJson?.let { gson.fromJson(it, BackupManifest::class.java) }
            ?: throw IllegalArgumentException("Manifest not found in backup archive")
        return UnpackedBackup(directory, manifest, oversized, warnings)
    }

    /** v1 and v2 backups are one JSON document with every section in it. */
    private fun unpackLegacy(raw: InputStream, format: BackupFormatDetector.Format, directory: File): UnpackedBackup {
        val stream = when (format) {
            BackupFormatDetector.Format.PXPL_V2_GZIP -> {
                skipFully(raw, BackupFormatDetector.PXPL_MAGIC_SIZE)
                GZIPInputStream(raw)
            }
            BackupFormatDetector.Format.LEGACY_GZIP -> GZIPInputStream(raw)
            else -> raw
        }
        val bytes = ByteArrayOutputStream()
        copyLimited(stream, MAX_LEGACY_BACKUP_BYTES.toLong(), onRead = bytes::write, onTooLarge = ::tooLarge)
        val (manifest, modules) = legacyAdapter.adapt(bytes.toString("UTF-8"), gson)
        modules.forEach { (key, json) -> UnpackedBackup.payloadFile(directory, key).writeText(json) }
        return UnpackedBackup(directory, manifest)
    }

    private fun tooLarge(): Nothing =
        throw ValidationError("FILE_TOO_LARGE", "Backup exceeds the safety limits.").toException()

    /** Reads [input] to its end, or until more than [maxBytes] were read; then [onTooLarge] is called. */
    private inline fun copyLimited(
        input: InputStream,
        maxBytes: Long,
        onRead: (buffer: ByteArray, offset: Int, count: Int) -> Unit,
        onTooLarge: () -> Unit
    ) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) return
            total += read
            onRead(buffer, 0, read)
            if (total > maxBytes) {
                onTooLarge()
                return
            }
        }
    }

    private fun skipFully(input: InputStream, byteCount: Int) {
        repeat(byteCount) {
            if (input.read() == -1) throw IllegalArgumentException("Backup file is truncated.")
        }
    }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var count = 0L
            private set

        override fun read(): Int = super.read().also { if (it != -1) count++ }

        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) count += it }
    }
}
