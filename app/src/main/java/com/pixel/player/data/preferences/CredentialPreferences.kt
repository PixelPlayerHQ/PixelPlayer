package com.pixel.player.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import timber.log.Timber
import java.io.CharConversionException
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.Security
import javax.crypto.AEADBadTagException

private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
private const val OPEN_ATTEMPTS = 3
private const val RETRY_DELAY_MS = 50L

/**
 * The preferences file sign-ins are kept in.
 *
 * @property isFallback The encrypted file couldn't be opened this time and may hold sign-ins that
 *   [prefs] lacks, so an empty [prefs] doesn't mean there are none.
 */
class CredentialPreferences(val prefs: SharedPreferences, val isFallback: Boolean)

/**
 * Opens the encrypted preferences file [name].
 *
 * The Android Keystore can fail for a moment, so opening is tried a few times. Only a file that is
 * certainly unreadable is replaced by a new one, and a copy of it is kept. While the Keystore keeps
 * failing, the unencrypted `<name>_plain` file in the app's private storage takes its place and the
 * encrypted one stays as it is.
 */
fun openCredentialPreferences(context: Context, name: String): CredentialPreferences = try {
    val prefs = openOrReplace(
        // Without the provider there is nothing to wait for.
        attempts = if (Security.getProvider(KEYSTORE_PROVIDER) != null) OPEN_ATTEMPTS else 1,
        retryDelayMs = RETRY_DELAY_MS,
        setAside = { setAside(context, name) },
        open = { openEncrypted(context, name) }
    )
    CredentialPreferences(prefs, isFallback = false)
} catch (e: Exception) {
    Timber.e(e, "Credentials: could not open %s, using the unencrypted file", name)
    CredentialPreferences(plainCredentialPreferences(context, name), isFallback = true)
}

/** Calls [open] up to [attempts] times, and once more after [setAside] when the file itself is broken. */
internal fun <T> openOrReplace(attempts: Int, retryDelayMs: Long, setAside: () -> Unit, open: () -> T): T {
    repeat(attempts - 1) {
        try {
            return open()
        } catch (e: Exception) {
            Timber.w(e, "Credentials: could not open the encrypted file, trying again")
            Thread.sleep(retryDelayMs)
        }
    }
    try {
        return open()
    } catch (e: Exception) {
        if (!isUnreadableFile(e)) throw e
        Timber.e(e, "Credentials: the encrypted file is unreadable, starting a new one")
    }
    setAside()
    return open()
}

/**
 * Whether [error] proves the file itself broken: written with another key or changed since
 * ([AEADBadTagException]), a key set that isn't hexadecimal ([CharConversionException]) or doesn't
 * parse (Tink's own [IOException] class), or one Tink refuses, a plain [GeneralSecurityException]
 * without a cause. Everything else can pass, as Keystore failures do: they arrive as subclasses, as
 * the cause or as runtime exceptions.
 */
private fun isUnreadableFile(error: Exception): Boolean {
    if (generateSequence<Throwable>(error) { it.cause }.any { it is AEADBadTagException }) return true
    if (error.cause != null) return false
    return error is CharConversionException ||
        error.javaClass == GeneralSecurityException::class.java ||
        (error is IOException && !error.javaClass.name.startsWith("java."))
}

/**
 * The file that takes the place of the encrypted file [name] while that can't be opened. Whoever
 * opens the encrypted one again has to move the sign-ins out of here: they are not encrypted.
 */
fun plainCredentialPreferences(context: Context, name: String): SharedPreferences =
    context.getSharedPreferences("${name}_plain", Context.MODE_PRIVATE)

/** Puts [values], as [SharedPreferences.getAll] returns them, of the types sign-ins are saved with. */
fun SharedPreferences.Editor.putAll(values: Map<String, *>): SharedPreferences.Editor = apply {
    values.forEach { (key, value) ->
        when (value) {
            is String -> putString(key, value)
            is Boolean -> putBoolean(key, value)
            is Long -> putLong(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstanceTo(HashSet<String>()))
        }
    }
}

private fun setAside(context: Context, name: String) {
    val file = File(context.dataDir, "shared_prefs/$name.xml")
    if (file.isFile) file.copyTo(File(context.noBackupFilesDir, "$name.unreadable.xml"), overwrite = true)
    context.deleteSharedPreferences(name)
}

private fun openEncrypted(context: Context, name: String): SharedPreferences {
    val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()
    return EncryptedSharedPreferences.create(
        context,
        name,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
}
