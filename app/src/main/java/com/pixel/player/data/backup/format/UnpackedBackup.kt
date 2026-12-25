package com.pixel.player.data.backup.format

import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.ValidationError
import java.io.File

/**
 * A backup file unpacked into [directory], whatever its original format or encryption: one JSON
 * file per section, and the [manifest] that describes them.
 */
class UnpackedBackup(
    val directory: File,
    val manifest: BackupManifest,
    /** Sections left out because they are over [BackupReader.MAX_MODULE_PAYLOAD_BYTES]. */
    val oversizedModules: Set<String> = emptySet(),
    /** Problems that don't prevent restoring the rest. */
    val warnings: List<ValidationError> = emptyList()
) {
    /** The JSON of section [moduleKey]. It doesn't exist when the backup file lacks it. */
    fun payload(moduleKey: String): File = payloadFile(directory, moduleKey)

    fun delete() {
        directory.deleteRecursively()
    }

    companion object {
        fun payloadFile(directory: File, moduleKey: String): File = File(directory, "$moduleKey.json")
    }
}
