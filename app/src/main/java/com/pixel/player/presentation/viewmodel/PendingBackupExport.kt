package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.pixel.player.data.backup.model.BackupSection

/**
 * The backup the user has set up, while the system's save dialog is open. The app can be restarted
 * behind that dialog, so the choices are kept in [savedState]. The password isn't, because saved
 * state is written to disk; [passwordLost] tells when it has to be asked for again.
 */
internal class PendingBackupExport(private val savedState: SavedStateHandle) {
    private var password: String? = null

    /** The file chosen for a backup that still needs its password. */
    var fileAwaitingPassword: String?
        get() = savedState[KEY_FILE]
        set(value) {
            savedState[KEY_FILE] = value
        }

    val sections: Set<BackupSection>
        get() = savedState.get<ArrayList<String>>(KEY_SECTIONS).orEmpty()
            .mapNotNullTo(LinkedHashSet(), BackupSection::fromKey)

    val passwordLost: Boolean
        get() = savedState.get<Boolean>(KEY_ENCRYPTED) == true && password == null

    fun start(sections: Set<BackupSection>, password: String?) {
        savedState[KEY_SECTIONS] = sections.mapTo(ArrayList()) { it.key }
        savedState[KEY_ENCRYPTED] = password != null
        fileAwaitingPassword = null
        this.password = password
    }

    /** Hands the password out once, null for a backup without one, and forgets the export. */
    fun finish(): String? = password.also { clear() }

    fun clear() {
        password = null
        savedState.remove<Any>(KEY_SECTIONS)
        savedState.remove<Any>(KEY_ENCRYPTED)
        savedState.remove<Any>(KEY_FILE)
    }

    private companion object {
        const val KEY_SECTIONS = "backup_export_sections"
        const val KEY_ENCRYPTED = "backup_export_encrypted"
        const val KEY_FILE = "backup_export_file"
    }
}
