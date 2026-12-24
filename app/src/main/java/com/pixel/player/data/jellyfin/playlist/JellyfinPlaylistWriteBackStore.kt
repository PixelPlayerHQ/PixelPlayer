package com.pixel.player.data.jellyfin.playlist

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOp
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOpCodec
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pending playlist ops and read-only playlist ids, kept per Jellyfin account. `account` is the
 * opaque storage id [JellyfinPlaylistWriteBack] derives from the user id.
 *
 * The ops are the Subsonic write-back's [NavidromePlaylistOp]s: both servers take the same
 * changes, keyed by server song ids.
 */
interface JellyfinPlaylistWriteBackStore {
    fun ops(account: String): List<NavidromePlaylistOp>

    /** Returns once [ops] are on disk: what follows (a request, a changed playlist id) relies on them. */
    suspend fun setOps(account: String, ops: List<NavidromePlaylistOp>)

    /** Server ids of the playlists the server refused to let this account change. */
    fun readOnlyPlaylistIds(account: String): Set<String>
    fun setReadOnlyPlaylistIds(account: String, ids: Set<String>)

    fun clear(account: String)
}

/**
 * Plain (unencrypted) preferences: the entries hold playlist ids, names and song ids, no
 * credentials, and the keys carry only the hashed account id.
 */
@Singleton
class SharedPreferencesJellyfinPlaylistWriteBackStore @Inject constructor(
    @ApplicationContext context: Context
) : JellyfinPlaylistWriteBackStore {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun ops(account: String): List<NavidromePlaylistOp> =
        NavidromePlaylistOpCodec.decode(prefs.getString(opsKey(account), null))

    override suspend fun setOps(account: String, ops: List<NavidromePlaylistOp>) = withContext(Dispatchers.IO) {
        prefs.edit(commit = true) {
            if (ops.isEmpty()) remove(opsKey(account)) else putString(opsKey(account), NavidromePlaylistOpCodec.encode(ops))
        }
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
        const val PREFS_NAME = "jellyfin_playlist_write_back"
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class JellyfinPlaylistWriteBackModule {
    @Binds
    abstract fun bindStore(impl: SharedPreferencesJellyfinPlaylistWriteBackStore): JellyfinPlaylistWriteBackStore

    @Binds
    abstract fun bindRetryScheduler(impl: WorkManagerJellyfinPlaylistRetryScheduler): JellyfinPlaylistRetryScheduler
}
