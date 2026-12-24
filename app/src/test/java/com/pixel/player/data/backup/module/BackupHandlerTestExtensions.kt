package com.pixel.player.data.backup.module

import java.io.StringWriter

/** The stream functions of [BackupModuleHandler] with the JSON as a string. */
suspend fun BackupModuleHandler.export(): String = StringWriter().also { export(it) }.toString()

suspend fun BackupModuleHandler.snapshot(): String = StringWriter().also { snapshot(it) }.toString()

suspend fun BackupModuleHandler.restore(
    payload: String,
    songMetadata: Map<String, BackupSongMetadata> = emptyMap()
) = restore(payload.reader(), songMetadata)

suspend fun BackupModuleHandler.rollback(snapshot: String) = rollback(snapshot.reader())
