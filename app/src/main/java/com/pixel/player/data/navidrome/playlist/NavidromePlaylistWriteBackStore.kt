package com.pixel.player.data.navidrome.playlist

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.pixel.player.data.worker.WorkManagerNavidromePlaylistRetryScheduler
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pending playlist ops and read-only playlist ids, kept per Subsonic account. `account` is the
 * opaque storage id [NavidromePlaylistWriteBack] derives from the server URL and user name.
 */
interface NavidromePlaylistWriteBackStore {
    fun ops(account: String): List<NavidromePlaylistOp>

    /** Writes to disk before it returns, so not for the main thread. */
    fun setOps(account: String, ops: List<NavidromePlaylistOp>)

    /** Server ids of the playlists this account can't edit. */
    fun readOnlyPlaylistIds(account: String): Set<String>
    fun setReadOnlyPlaylistIds(account: String, ids: Set<String>)

    fun clear(account: String)
}

/**
 * Plain (unencrypted) preferences: the entries hold playlist ids, names and song ids, no
 * credentials, and the keys carry only the hashed account id.
 */
@Singleton
class SharedPreferencesNavidromePlaylistWriteBackStore @Inject constructor(
    @ApplicationContext context: Context
) : NavidromePlaylistWriteBackStore {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun ops(account: String): List<NavidromePlaylistOp> =
        NavidromePlaylistOpCodec.decode(prefs.getString(opsKey(account), null))

    override fun setOps(account: String, ops: List<NavidromePlaylistOp>) = prefs.edit(commit = true) {
        if (ops.isEmpty()) remove(opsKey(account)) else putString(opsKey(account), NavidromePlaylistOpCodec.encode(ops))
    }

    override fun readOnlyPlaylistIds(account: String): Set<String> =
        prefs.getStringSet(readOnlyKey(account), null)?.toSet().orEmpty()

    override fun setReadOnlyPlaylistIds(account: String, ids: Set<String>) = prefs.edit {
        if (ids.isEmpty()) remove(readOnlyKey(account)) else putStringSet(readOnlyKey(account), ids)
    }

    override fun clear(account: String) = prefs.edit {
        remove(opsKey(account))
        remove(readOnlyKey(account))
    }

    private fun opsKey(account: String) = "$account:ops"
    private fun readOnlyKey(account: String) = "$account:read_only"

    private companion object {
        const val PREFS_NAME = "navidrome_playlist_write_back"
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class NavidromePlaylistWriteBackModule {
    @Binds
    abstract fun bindStore(impl: SharedPreferencesNavidromePlaylistWriteBackStore): NavidromePlaylistWriteBackStore

    @Binds
    abstract fun bindRetryScheduler(impl: WorkManagerNavidromePlaylistRetryScheduler): NavidromePlaylistRetryScheduler
}
