package com.pixel.player.data.backup.format

import android.content.Context
import android.os.Build
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupValidationResult
import com.pixel.player.data.backup.model.DeviceInfo
import com.pixel.player.data.backup.model.toException
import com.pixel.player.data.backup.module.BackupModuleHandler
import com.pixel.player.data.backup.module.BackupSongMetadata
import com.pixel.player.data.backup.module.BackupSongResolver
import com.pixel.player.data.backup.validation.ValidationPipeline
import com.pixel.player.di.BackupGson
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.Writer
import javax.inject.Inject
import javax.inject.Singleton

/** Packs app data into a plain backup archive. */
@Singleton
class BackupArchiver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val writer: BackupWriter,
    private val reader: BackupReader,
    private val validationPipeline: ValidationPipeline,
    private val songResolver: BackupSongResolver,
    private val handlers: Map<BackupSection, @JvmSuppressWildcards BackupModuleHandler>,
    @BackupGson private val gson: Gson
) {
    /**
     * Writes [sections] to [archive] and checks it the way a restore does, using [scratch] as a
     * temporary directory. Fails rather than leave an archive that couldn't be restored.
     */
    suspend fun pack(
        archive: File,
        sections: Set<BackupSection>,
        scratch: File,
        onSection: (BackupSection) -> Unit = {}
    ): BackupManifest {
        val modules = LinkedHashMap<String, suspend (Writer) -> Unit>()
        sections.forEach { section ->
            val handler = handlers.getValue(section)
            modules[section.key] = { out ->
                onSection(section)
                handler.export(out)
            }
        }
        modules[BackupManifest.SONG_METADATA_KEY] = { out -> writeSongMetadata(sections, out) }
        val manifest = writer.pack(archive, newManifest(), modules)
        check(archive, sections, scratch)
        return manifest
    }

    private suspend fun writeSongMetadata(sections: Set<BackupSection>, out: Writer) {
        val songIds = sections.flatMapTo(HashSet()) { handlers.getValue(it).songIds() }
        val type = TypeToken.getParameterized(Map::class.java, String::class.java, BackupSongMetadata::class.java).type
        gson.toJson(songResolver.metadataFor(songIds), type, out)
    }

    private fun check(archive: File, sections: Set<BackupSection>, scratch: File) {
        val backup = reader.unpack(archive, scratch)
        try {
            sections.forEach { section ->
                val result = validationPipeline.validateModulePayload(section, backup.payload(section.key), backup.manifest)
                if (result is BackupValidationResult.Invalid) {
                    result.fatalErrors.firstOrNull()?.let { throw it.toException(section) }
                }
            }
        } finally {
            backup.delete()
        }
    }

    private fun newManifest(): BackupManifest {
        val packageInfo = try {
            context.packageManager.getPackageInfo(context.packageName, 0)
        } catch (_: Exception) { null }
        return BackupManifest(
            schemaVersion = BackupManifest.CURRENT_SCHEMA_VERSION,
            appVersion = packageInfo?.versionName ?: "unknown",
            appVersionCode = packageInfo?.longVersionCode?.toInt() ?: 0,
            createdAt = System.currentTimeMillis(),
            deviceInfo = DeviceInfo(
                manufacturer = Build.MANUFACTURER.orEmpty(),
                model = Build.MODEL.orEmpty(),
                androidVersion = Build.VERSION.SDK_INT
            )
        )
    }
}
