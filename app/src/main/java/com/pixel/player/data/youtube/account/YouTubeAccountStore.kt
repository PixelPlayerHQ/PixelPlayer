package com.pixel.player.data.youtube.account

import android.content.Context
import android.content.SharedPreferences
import com.pixel.player.data.preferences.openCredentialPreferences
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeProblem
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import timber.log.Timber

/** [login] is null once YouTube no longer accepts it. */
@Serializable
internal class StoredYouTubeAccount(
    /** Made up at every sign-in, to tell answers for an earlier account from those for this one. */
    val id: String,
    val name: String,
    val handle: String?,
    val avatarUrl: String?,
    val login: YouTubeLogin?,
) {
    fun with(login: YouTubeLogin?) = StoredYouTubeAccount(id, name, handle, avatarUrl, login)

    override fun toString(): String = "StoredYouTubeAccount"
}

/** Blocks, and is only used by one caller at a time. */
internal interface YouTubeAccountStore {
    fun read(): StoredYouTubeAccount?

    /** @throws YouTubeException if it can't be kept safe */
    fun write(account: StoredYouTubeAccount)

    /** @throws YouTubeException if [write] would fail anyway */
    fun requireSafe()

    fun clear()
}

/**
 * The account in an encrypted file. A Google session opens more than music, so unlike other
 * sign-ins it is never put in the unencrypted file that stands in while the Keystore fails.
 */
internal class EncryptedYouTubeAccountStore(private val context: Context) : YouTubeAccountStore {
    private var opened: SharedPreferences? = null

    override fun read(): StoredYouTubeAccount? = try {
        open()?.getString(KEY_ACCOUNT, null)?.let { Json.decodeFromString<StoredYouTubeAccount>(it) }
    } catch (e: SecurityException) {
        Timber.w(e, "Could not decrypt the YouTube account")
        null
    } catch (_: SerializationException) {
        // Its message would quote the content.
        Timber.w("Could not read the YouTube account")
        null
    }

    override fun write(account: StoredYouTubeAccount) {
        val isWritten = try {
            open()?.edit()?.putString(KEY_ACCOUNT, Json.encodeToString(account))?.commit() == true
        } catch (e: SecurityException) {
            Timber.w(e, "Could not encrypt the YouTube account")
            false
        }
        if (!isWritten) throw unsafe()
    }

    override fun requireSafe() {
        if (open() == null) throw unsafe()
    }

    override fun clear() {
        val isCleared = try {
            open()?.edit()?.remove(KEY_ACCOUNT)?.commit() == true
        } catch (e: SecurityException) {
            Timber.w(e, "Could not open the YouTube account to remove it")
            false
        }
        if (!isCleared) {
            opened = null
            if (!context.deleteSharedPreferences(FILE)) Timber.e("Could not delete the YouTube account")
        }
    }

    /** Null while there is no encrypted file to be had. The next call tries again. */
    private fun open(): SharedPreferences? = opened
        ?: openCredentialPreferences(context, FILE).takeUnless { it.isFallback }?.prefs?.also { opened = it }

    private fun unsafe() =
        YouTubeException(YouTubeProblem.UNAVAILABLE, "This device can't store the account encrypted right now")

    private companion object {
        /** Kept out of Android's backups, see data_extraction_rules.xml. */
        const val FILE = "youtube_account_prefs"
        const val KEY_ACCOUNT = "account"
    }
}
