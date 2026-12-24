package com.pixel.player.utils

import androidx.annotation.StringRes
import com.pixel.player.R
import com.pixel.player.data.model.Lyrics
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import timber.log.Timber

data class ValidatedLyricsImport(
    val sanitizedContent: String,
    val parsedLyrics: Lyrics
)

enum class LyricsImportFailureReason {
    UNSUPPORTED_EXTENSION,
    UNSUPPORTED_MIME_TYPE,
    FILE_TOO_LARGE,
    EMPTY_CONTENT,
    INVALID_ENCODING,
    INVALID_LYRICS_CONTENT
}

sealed interface LyricsImportValidationResult {
    data class Valid(val value: ValidatedLyricsImport) : LyricsImportValidationResult
    data class Invalid(val reason: LyricsImportFailureReason) : LyricsImportValidationResult
}

object LyricsImportSecurity {
    const val MAX_LYRICS_FILE_BYTES = 256 * 1024

    // TTML files from Apple Music and other sources are verbose XML and
    // routinely exceed 256 KB. Give them a separate higher ceiling while
    // keeping the tighter limit for plain LRC files.
    const val MAX_TTML_FILE_BYTES = 1024 * 1024 // 1 MB

    private enum class LyricsDocumentFormat(
        val extension: String,
        val allowedMimeTypes: Set<String>
    ) {
        LRC(
            extension = "lrc",
            allowedMimeTypes = setOf(
                "text/plain",
                "text/x-lrc",
                "application/octet-stream",
                "application/x-subrip",
                "application/lrc",
                "application/x-lrc"
            )
        ),
        TTML(
            extension = "ttml",
            allowedMimeTypes = setOf(
                "application/ttml+xml",
                "application/xml",
                "text/xml",
                "text/plain",
                "application/octet-stream"
            )
        )
    }

    fun pickerMimeTypes(): Array<String> =
        LyricsDocumentFormat.entries
            .flatMap { it.allowedMimeTypes }
            .distinct()
            .toTypedArray()

    fun supportedFileExtensions(): List<String> =
        LyricsDocumentFormat.entries.map { it.extension }

    fun validateImportedLyricsFile(
        fileName: String?,
        mimeType: String?,
        inputStream: InputStream,
        reportedSizeBytes: Long? = null
    ): LyricsImportValidationResult {
        val format = resolveDocumentFormat(fileName)
            ?: return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.UNSUPPORTED_EXTENSION)

        if (!hasSupportedMimeType(format, mimeType)) {
            return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.UNSUPPORTED_MIME_TYPE)
        }
        val maxBytes = maxFileBytesFor(format)
        if (reportedSizeBytes != null && reportedSizeBytes > maxBytes) {
            return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.FILE_TOO_LARGE)
        }

        val payload = readBytesWithLimit(inputStream, maxBytes + 1)
            ?: return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.FILE_TOO_LARGE)

        return validatePayload(payload, format)
    }

    fun validateLocalLyricsFile(file: File): LyricsImportValidationResult {
        val format = resolveDocumentFormat(file.name)
            ?: return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.UNSUPPORTED_EXTENSION)

        if (!file.exists() || !file.canRead()) {
            return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.EMPTY_CONTENT)
        }

        val maxBytes = maxFileBytesFor(format)
        if (file.length() > maxBytes) {
            return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.FILE_TOO_LARGE)
        }

        return runCatching {
            file.inputStream().buffered().use { input ->
                val payload = readBytesWithLimit(input, maxBytes + 1)
                    ?: return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.FILE_TOO_LARGE)
                validatePayload(payload, format)
            }
        }.getOrElse {
            LyricsImportValidationResult.Invalid(LyricsImportFailureReason.INVALID_ENCODING)
        }
    }

    @StringRes
    fun messageFor(reason: LyricsImportFailureReason): Int {
        return when (reason) {
            LyricsImportFailureReason.UNSUPPORTED_EXTENSION ->
                R.string.lyrics_import_error_extension
            LyricsImportFailureReason.UNSUPPORTED_MIME_TYPE ->
                R.string.lyrics_import_error_type
            LyricsImportFailureReason.FILE_TOO_LARGE ->
                R.string.lyrics_import_error_too_large
            LyricsImportFailureReason.EMPTY_CONTENT ->
                R.string.lyrics_import_error_empty
            LyricsImportFailureReason.INVALID_ENCODING ->
                R.string.lyrics_import_error_encoding
            LyricsImportFailureReason.INVALID_LYRICS_CONTENT ->
                R.string.lyrics_import_error_invalid
        }
    }

    private fun validatePayload(
        payload: ByteArray,
        format: LyricsDocumentFormat
    ): LyricsImportValidationResult {
        if (payload.isEmpty()) {
            return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.EMPTY_CONTENT)
        }
        if (payload.size > maxFileBytesFor(format)) {
            return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.FILE_TOO_LARGE)
        }

        val decoded = decodeText(payload)
            ?: return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.INVALID_ENCODING)
        if (format == LyricsDocumentFormat.TTML && decoded.contains("<!DOCTYPE", ignoreCase = true)) {
            return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.INVALID_LYRICS_CONTENT)
        }

        // A .ttml file is stored as the LRC it converts to, unless it holds LRC already.
        val converted = if (format == LyricsDocumentFormat.TTML) TtmlLyricsParser.parseToEnhancedLrc(decoded) else null
        val sanitized = sanitizeImportedLyrics(converted ?: decoded)
        if (sanitized.isBlank()) {
            return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.EMPTY_CONTENT)
        }
        val parsed = LyricsUtils.parseLyrics(sanitized)
        if (parsed.synced.isNullOrEmpty()) {
            return LyricsImportValidationResult.Invalid(LyricsImportFailureReason.INVALID_LYRICS_CONTENT)
        }
        return LyricsImportValidationResult.Valid(
            ValidatedLyricsImport(sanitizedContent = sanitized, parsedLyrics = parsed)
        )
    }

    private fun resolveDocumentFormat(fileName: String?): LyricsDocumentFormat? {
        val normalized = fileName
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.lowercase()
            ?: return null
        return LyricsDocumentFormat.entries.firstOrNull { it.extension == normalized }
    }

    private fun hasSupportedMimeType(
        format: LyricsDocumentFormat,
        mimeType: String?
    ): Boolean {
        val normalized = mimeType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase()
            .orEmpty()

        if (normalized.isBlank()) return true
        return normalized in format.allowedMimeTypes
    }

    private fun maxFileBytesFor(format: LyricsDocumentFormat): Int =
        if (format == LyricsDocumentFormat.TTML) MAX_TTML_FILE_BYTES else MAX_LYRICS_FILE_BYTES

    private fun readBytesWithLimit(inputStream: InputStream, maxBytes: Int): ByteArray? {
        val output = ByteArrayOutputStream(minOf(DEFAULT_BUFFER_SIZE, maxBytes))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0

        while (true) {
            val read = inputStream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                return null
            }
            output.write(buffer, 0, read)
        }

        return output.toByteArray()
    }

    private fun decodeText(payload: ByteArray): String? = when {
        payload.startsWithUtf8Bom() -> payload.decodeOrNull(Charsets.UTF_8, offset = 3)
        payload.startsWithUtf16LeBom() -> payload.decodeOrNull(Charsets.UTF_16LE, offset = 2)
        payload.startsWithUtf16BeBom() -> payload.decodeOrNull(Charsets.UTF_16BE, offset = 2)
        else -> payload.decodeOrNull(Charsets.UTF_8) ?: LegacyTextDecoder.decode(payload)
    }.also { if (it == null) Timber.w("Skipping a lyrics file in an unknown encoding (%d bytes)", payload.size) }

    private fun sanitizeImportedLyrics(rawText: String): String {
        return rawText
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .let(::stripInvisibleCharacters)
            .trim()
    }

    private fun ByteArray.startsWithUtf8Bom(): Boolean =
        size >= 3 &&
            this[0] == 0xEF.toByte() &&
            this[1] == 0xBB.toByte() &&
            this[2] == 0xBF.toByte()

    private fun ByteArray.startsWithUtf16LeBom(): Boolean =
        size >= 2 &&
            this[0] == 0xFF.toByte() &&
            this[1] == 0xFE.toByte()

    private fun ByteArray.startsWithUtf16BeBom(): Boolean =
        size >= 2 &&
            this[0] == 0xFE.toByte() &&
            this[1] == 0xFF.toByte()
}
