package com.lostf1sh.pixelplayeross.data.navidrome

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import timber.log.Timber
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Whether any Navidrome / Subsonic account may be saved, known without opening the encrypted
 * [NavidromeAccountStore]. The file holds that one yes or no and nothing about the accounts.
 *
 * Only a store that was empty when it was opened records a no. Installs from before this flag, an
 * unreadable file and a removed last account all count as "maybe", which costs one opening of the
 * store and hides nothing. Kept in `noBackupFilesDir`: the accounts aren't in backups either, so a
 * restored answer would be about another install.
 */
@Singleton
class NavidromeAccountPresence internal constructor(locateFile: () -> File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this({ File(context.noBackupFilesDir, FILE_NAME) })

    private val file by lazy(locateFile)
    private val current by lazy { MutableStateFlow(read() ?: true) }

    /** False while no account is saved, true when unsure. Reads the file on first use, so collect it off the main thread. */
    val mayHaveAccounts: Flow<Boolean> = flow { emitAll(current) }

    /** The current value of [mayHaveAccounts]; also reads the file on first use. */
    fun mayHaveAccountsNow(): Boolean = current.value

    /** Records what the opened store holds. */
    @Synchronized
    internal fun update(hasAccounts: Boolean) {
        if (read() != hasAccounts) save(hasAccounts)
        current.value = hasAccounts
    }

    private fun read(): Boolean? = try {
        when (if (file.isFile) file.readText() else null) {
            YES -> true
            NO -> false
            else -> null
        }
    } catch (e: IOException) {
        Timber.w(e, "NavidromeAccounts: Could not read whether an account is saved")
        null
    }

    private fun save(hasAccounts: Boolean) {
        try {
            file.writeText(if (hasAccounts) YES else NO)
        } catch (e: IOException) {
            Timber.w(e, "NavidromeAccounts: Could not save whether an account is saved")
            // A missing file means "maybe"; an outdated no would hide the account on the next start.
            file.delete()
        }
    }

    private companion object {
        const val FILE_NAME = "navidrome_has_accounts"
        const val YES = "1"
        const val NO = "0"
    }
}
