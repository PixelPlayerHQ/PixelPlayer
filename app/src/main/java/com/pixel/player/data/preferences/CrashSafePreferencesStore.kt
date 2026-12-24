package com.pixel.player.data.preferences

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.io.IOException
import kotlin.properties.ReadOnlyProperty

/**
 * Preferences whose file cannot bring the app down. Reading an inaccessible file gives the
 * defaults, and a change that cannot be saved, for example because the storage is full, is logged
 * and dropped, so [data] keeps the old value. Code that relies on a change being saved writes
 * through [orThrow].
 */
internal class CrashSafePreferencesStore(
    val file: DataStore<Preferences>
) : DataStore<Preferences> {

    override val data: Flow<Preferences> = file.data.catch { error ->
        if (error !is IOException) throw error
        Timber.e(error, "Could not read preferences, using the defaults")
        emit(emptyPreferences())
    }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        try {
            file.updateData(transform)
        } catch (error: IOException) {
            Timber.e(error, "Could not save a preference")
            data.first()
        }
}

/** The same preferences, but failed reads and writes throw. */
internal val DataStore<Preferences>.orThrow: DataStore<Preferences>
    get() = (this as? CrashSafePreferencesStore)?.file ?: this

/**
 * Like [preferencesDataStore], but crash safe. A file with unreadable content is replaced by
 * [afterDamage].
 */
internal fun crashSafePreferencesDataStore(
    name: String,
    afterDamage: () -> Preferences = ::emptyPreferences,
    produceMigrations: (Context) -> List<DataMigration<Preferences>> = { emptyList() }
): ReadOnlyProperty<Context, DataStore<Preferences>> {
    val files = preferencesDataStore(
        name = name,
        corruptionHandler = ReplaceFileCorruptionHandler { error ->
            Timber.e(error, "The preferences file %s is damaged and starts over", name)
            afterDamage()
        },
        produceMigrations = produceMigrations
    )
    var store: DataStore<Preferences>? = null
    return ReadOnlyProperty { context, property ->
        store ?: CrashSafePreferencesStore(files.getValue(context, property)).also { store = it }
    }
}
