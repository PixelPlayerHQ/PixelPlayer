package com.pixel.player.data.backup.validation

import android.net.Uri
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupValidationResult
import com.pixel.player.data.backup.model.ValidationError
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ValidationPipeline @Inject constructor(
    private val fileValidator: BackupFileValidator,
    private val manifestValidator: ManifestValidator,
    private val moduleSchemaValidator: ModuleSchemaValidator
) {
    fun validateFile(uri: Uri): BackupValidationResult {
        return fileValidator.validate(uri)
    }

    fun validateManifest(manifest: BackupManifest): BackupValidationResult {
        return manifestValidator.validate(manifest)
    }

    /** Checks the unpacked JSON of [section] against the checksum in [manifest] and its schema. */
    fun validateModulePayload(
        section: BackupSection,
        payload: File,
        manifest: BackupManifest
    ): BackupValidationResult =
        checksumFault(section.key, payload, manifest)
            ?: payload.bufferedReader().use { moduleSchemaValidator.validate(section, it) }

    /** Checks the unpacked entry for [BackupManifest.SONG_METADATA_KEY]. */
    fun validateSongMetadata(payload: File, manifest: BackupManifest): BackupValidationResult =
        validateEntry(BackupManifest.SONG_METADATA_KEY, payload, manifest, JsonToken.BEGIN_OBJECT)

    /** Checks the unpacked entry for [BackupManifest.YOUTUBE_SONGS_KEY]. */
    fun validateYouTubeSongs(payload: File, manifest: BackupManifest): BackupValidationResult =
        validateEntry(BackupManifest.YOUTUBE_SONGS_KEY, payload, manifest, JsonToken.BEGIN_ARRAY)

    /** Checks the unpacked entry for [key], one of [BackupManifest.waitingModules]. */
    fun validateWaiting(key: String, payload: File, manifest: BackupManifest): BackupValidationResult =
        validateEntry(key, payload, manifest, JsonToken.BEGIN_OBJECT, JsonToken.BEGIN_ARRAY)

    private fun validateEntry(
        key: String,
        payload: File,
        manifest: BackupManifest,
        vararg starts: JsonToken
    ): BackupValidationResult {
        checksumFault(key, payload, manifest)?.let { return it }
        val startsRight = try {
            payload.bufferedReader().use { JsonReader(it).peek() in starts }
        } catch (_: IOException) {
            false
        }
        return if (startsRight) {
            BackupValidationResult.Valid
        } else {
            BackupValidationResult.Invalid(
                listOf(ValidationError("INVALID_JSON", "'$key' isn't the JSON it should be.", module = key))
            )
        }
    }

    private fun checksumFault(
        moduleKey: String,
        payload: File,
        manifest: BackupManifest
    ): BackupValidationResult.Invalid? {
        val fault = when {
            !payload.isFile -> ValidationError(
                "MISSING_MODULE", "Module '$moduleKey' not found in backup.", module = moduleKey
            )
            !manifestValidator.verifyChecksum(moduleKey, payload, manifest) -> ValidationError(
                "CHECKSUM_MISMATCH",
                "Checksum mismatch for module '$moduleKey'. The backup may be corrupted.",
                module = moduleKey
            )
            else -> return null
        }
        return BackupValidationResult.Invalid(listOf(fault))
    }
}
