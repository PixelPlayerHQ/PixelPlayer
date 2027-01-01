package com.pixel.player.data.backup.model

data class BackupManifest(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val appVersion: String = "",
    val appVersionCode: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    val deviceInfo: DeviceInfo = DeviceInfo(),
    val modules: Map<String, BackupModuleInfo> = emptyMap()
) {
    /**
     * The entries with records of [section] that still waited for the library when the backup was
     * made, and the generation each had there (see PendingRestoreStore). Like [SONG_METADATA_KEY]
     * they are no sections of their own.
     */
    fun waitingModules(section: BackupSection): Map<String, Int> = buildMap {
        val prefix = waitingKeyPrefix(section)
        modules.keys.forEach { key ->
            if (!key.startsWith(prefix)) return@forEach
            val generation = key.removePrefix(prefix).toIntOrNull() ?: return@forEach
            if (generation in 0..MAX_WAITING_GENERATION) put(key, generation)
        }
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 4
        const val MIN_SUPPORTED_VERSION = 1
        const val MANIFEST_FILENAME = "manifest.json"

        /**
         * Entry with the metadata of the songs the sections name only by id, keyed by that id. It
         * is listed in [modules] for its checksum, but isn't a section of its own.
         */
        const val SONG_METADATA_KEY = "song_metadata"

        /**
         * Entry with the songs of YouTube Music, which no scan and no server brings back. Like
         * [SONG_METADATA_KEY] it isn't a section of its own, and it is left out when there are none.
         */
        const val YOUTUBE_SONGS_KEY = "youtube_songs"

        /** More than any real backup has; a hand-made one can't ask for absurd amounts of work. */
        private const val MAX_WAITING_GENERATION = 999

        fun waitingKey(section: BackupSection, generation: Int): String = waitingKeyPrefix(section) + generation

        private fun waitingKeyPrefix(section: BackupSection) = "${section.key}_waiting_"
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
