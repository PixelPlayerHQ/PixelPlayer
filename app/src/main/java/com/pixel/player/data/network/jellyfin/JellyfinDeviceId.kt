package com.pixel.player.data.network.jellyfin

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The `DeviceId` this install names itself with on Jellyfin servers. A server keeps one session
 * per user and device id, so two installs sharing an id would sign each other out.
 *
 * Kept in `noBackupFilesDir`, so a phone set up from a backup or a device transfer gets its own
 * id, and outside the account's preferences, so signing out doesn't change it.
 */
@Singleton
class JellyfinDeviceId internal constructor(readOrCreate: () -> String) {

    @Inject
    constructor(@ApplicationContext context: Context) : this({ readOrCreate(File(context.noBackupFilesDir, FILE_NAME)) })

    /** Reads or creates the id's file on first use, so ask for it off the main thread. */
    val value: String by lazy(readOrCreate)

    internal companion object {
        private const val FILE_NAME = "jellyfin_device_id"

        fun readOrCreate(file: File): String {
            try {
                if (file.isFile) file.readText().trim().takeIf { it.isNotEmpty() }?.let { return it }
            } catch (e: IOException) {
                Timber.w(e, "JellyfinDeviceId: Could not read the device id")
            }
            val id = UUID.randomUUID().toString()
            try {
                file.writeText(id)
            } catch (e: IOException) {
                Timber.w(e, "JellyfinDeviceId: Could not save the device id")
            }
            return id
        }
    }
}
