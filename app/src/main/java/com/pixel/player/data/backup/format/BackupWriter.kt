package com.pixel.player.data.backup.format

import android.content.Context
import android.net.Uri
import com.google.gson.Gson
import com.pixel.player.R
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupModuleInfo
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.di.BackupGson
import com.pixel.player.utils.UserTextException
import com.pixel.player.utils.openReplacingOutputStream
import com.pixel.player.utils.userText
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import java.io.Writer
import java.security.DigestOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupWriter @Inject constructor(
    @ApplicationContext private val context: Context,
    @BackupGson private val gson: Gson
) {
    /**
     * Writes a plain archive to [archive]. Each of [modules] writes its JSON straight into the
     * archive, one after the other, so none of them has to fit in memory. The manifest comes last,
     * when the sizes and checksums are known; readers find entries by name. Returns the manifest
     * as written.
     */
    suspend fun pack(
        archive: File,
        manifest: BackupManifest,
        modules: Map<String, suspend (Writer) -> Unit>
    ): BackupManifest {
        val infos = LinkedHashMap<String, BackupModuleInfo>()
        archive.outputStream().buffered().use { output ->
            output.write(BackupFormatDetector.PXPL_MAGIC)
            ZipOutputStream(output).use { zip ->
                modules.forEach { (key, writePayload) ->
                    zip.putNextEntry(ZipEntry("$key.json"))
                    val entry = ModuleOutputStream(zip, key)
                    val writer = entry.writer(Charsets.UTF_8).buffered()
                    writePayload(writer)
                    writer.flush()
                    zip.closeEntry()
                    infos[key] = entry.info()
                }
                zip.putNextEntry(ZipEntry(BackupManifest.MANIFEST_FILENAME))
                zip.write(gson.toJson(manifest.copy(modules = infos)).toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return manifest.copy(modules = infos)
    }

    /**
     * Copies [archive] to [uri], replacing what is there. With a [passphrase], everything after
     * the magic is encrypted (see [BackupCrypto]). The result is read back, so a file the provider
     * didn't store as written is reported now and not when it is needed.
     */
    fun save(archive: File, uri: Uri, passphrase: String?) {
        val resolver = context.contentResolver
        val digest = MessageDigest.getInstance("SHA-256")
        resolver.openReplacingOutputStream(uri).use { raw ->
            val output = DigestOutputStream(raw, digest)
            archive.inputStream().use { input ->
                if (passphrase == null) {
                    input.copyTo(output)
                } else {
                    repeat(BackupFormatDetector.PXPL_MAGIC_SIZE) { output.write(input.read()) }
                    BackupCrypto.encryptingStream(output, passphrase).use { input.copyTo(it) }
                }
            }
        }
        val written = digest.digest()

        val savedFile = try {
            resolver.openInputStream(uri)
        } catch (e: Exception) {
            Timber.w(e, "Saved backup can't be read back for checking")
            null
        } ?: return
        val saved = savedFile.use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
            digest.digest()
        }
        if (!saved.contentEquals(written)) {
            throw UserTextException(userText(R.string.backup_error_write), "Saved file differs from the backup")
        }
    }

    /**
     * Measures one section on its way into the archive, and stops it at the size
     * [BackupReader] would refuse.
     */
    private class ModuleOutputStream(output: OutputStream, private val key: String) : FilterOutputStream(output) {
        private val digest = MessageDigest.getInstance("SHA-256")
        private val entries = JsonEntryCounter()
        private var size = 0L

        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

        override fun write(b: ByteArray, off: Int, len: Int) {
            size += len
            if (size > BackupReader.MAX_MODULE_PAYLOAD_BYTES) throw sectionTooLarge()
            digest.update(b, off, len)
            entries.accept(b, off, len)
            out.write(b, off, len)
        }

        fun info() = BackupModuleInfo(
            checksum = "sha256:" + digest.digest().joinToString("") { "%02x".format(it) },
            entryCount = entries.count,
            sizeBytes = size
        )

        private fun sectionTooLarge(): UserTextException {
            val text = userText(R.string.backup_error_section_too_large)
            val section = BackupSection.fromKey(key)
            return UserTextException(
                text = if (section == null) text else userText(R.string.backup_section_problem, userText(section.labelRes), text),
                detail = "Section $key is over ${BackupReader.MAX_MODULE_PAYLOAD_BYTES} bytes"
            )
        }
    }
}

/**
 * Counts the entries of a section while its bytes go by: those of the top-level JSON array or, in an
 * object such as the playlists section, of the first array directly inside it. A document without
 * either is one entry.
 */
internal class JsonEntryCounter {
    /** The [depth] inside the counted array, or 0 until it starts. */
    private var listDepth = 0
    private var isListClosed = false
    private var started = false
    private var hasEntry = false
    private var separators = 0
    private var depth = 0
    private var inString = false
    private var escaped = false

    val count: Int
        get() = when {
            !started -> 0
            listDepth == 0 -> 1
            hasEntry -> separators + 1
            else -> 0
        }

    fun accept(bytes: ByteArray, offset: Int, length: Int) {
        for (index in offset until offset + length) accept(bytes[index].toInt().toChar())
    }

    private fun accept(char: Char) {
        if (inString) {
            when {
                escaped -> escaped = false
                char == '\\' -> escaped = true
                char == '"' -> inString = false
            }
            return
        }
        if (char == ' ' || char == '\n' || char == '\r' || char == '\t') return
        started = true
        val isInList = listDepth > 0 && depth == listDepth && !isListClosed
        if (isInList) {
            when (char) {
                ']' -> isListClosed = true
                ',' -> separators++
                else -> hasEntry = true
            }
        } else if (char == '[' && listDepth == 0 && depth <= 1) {
            listDepth = depth + 1
        }
        when (char) {
            '"' -> inString = true
            '[', '{' -> depth++
            ']', '}' -> depth--
        }
    }
}
