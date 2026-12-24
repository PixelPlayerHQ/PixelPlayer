package com.pixel.player.data.backup.restore

import com.pixel.player.R
import com.pixel.player.data.backup.format.UnpackedBackup
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.ModuleRestoreDetail
import com.pixel.player.data.backup.model.RestoreIssue
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.utils.userText
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RestorePlanner @Inject constructor() {
    /**
     * What [backup], picked at [backupUri], can restore. Everything usable starts selected; a
     * section too large to restore is left out with a warning, so the others still can be.
     */
    fun buildRestorePlan(backup: UnpackedBackup, backupUri: String): RestorePlan {
        val manifest = backup.manifest
        val sections = manifest.modules.keys.mapNotNull(BackupSection::fromKey)
        val (oversized, available) = sections.partition { it.key in backup.oversizedModules }
        val availableModules = available.toSet()

        val warnings = buildList {
            if (manifest.schemaVersion < 3) {
                add(RestoreIssue(userText(R.string.backup_warning_legacy_schema, manifest.schemaVersion)))
            }
            oversized.forEach { section ->
                add(RestoreIssue(userText(R.string.backup_warning_section_too_large), section))
            }
        }

        return RestorePlan(
            manifest = manifest,
            backupUri = backupUri,
            availableModules = availableModules,
            selectedModules = availableModules,
            moduleDetails = availableModules.associateWith { section ->
                val info = manifest.modules.getValue(section.key)
                ModuleRestoreDetail(entryCount = info.entryCount, sizeBytes = info.sizeBytes)
            },
            warnings = warnings
        )
    }
}
