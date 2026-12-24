package com.pixel.player.data.backup.model

data class BackupManifest(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val appVersion: String = "",
    val appVersionCode: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val deviceInfo: DeviceInfo = DeviceInfo(),
    val modules: Map<String, BackupModuleInfo> = emptyMap()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 4
        const val MIN_SUPPORTED_VERSION = 1
        const val MANIFEST_FILENAME = "manifest.json"

        /**
         * Entry with the metadata of the songs the sections name only by id, keyed by that id. It
         * is listed in [modules] for its checksum, but isn't a section of its own.
         */
        const val SONG_METADATA_KEY = "song_metadata"
    }
}

data class DeviceInfo(
    val manufacturer: String = "",
    val model: String = "",
    val androidVersion: Int = 0
)

data class BackupModuleInfo(
    val checksum: String = "",
    val entryCount: Int = 0,
    val sizeBytes: Long = 0
)
