package com.lostf1sh.pixelplayeross.data.jellyfin

import android.content.Context
import com.lostf1sh.pixelplayeross.data.stream.CloudArtistCredit
import com.lostf1sh.pixelplayeross.data.stream.CloudArtistCreditCodec
import dagger.hilt.android.qualifiers.ApplicationContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Jellyfin song id to the song's `Artists` / `AlbumArtists` lists, for the library songs of the
 * last library sync whose lists say more than their joined credit strings.
 *
 * Kept out of Room (no schema change) and in `noBackupFilesDir`, next to the song cache it
 * describes, which backups don't carry either.
 */
@Singleton
class JellyfinArtistCreditsStore internal constructor(private val file: File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.noBackupFilesDir, FILE_NAME))

    private val lock = Any()

    fun read(): Map<String, CloudArtistCredit> {
        val json = synchronized(lock) {
            try {
                if (file.isFile) file.readText() else null
            } catch (e: IOException) {
                Timber.w(e, "$TAG: Could not read artist credits")
                null
            }
        } ?: return emptyMap()
        return CloudArtistCreditCodec.decode(json)
    }

    fun write(credits: Map<String, CloudArtistCredit>) {
        val json = CloudArtistCreditCodec.encode(credits)
        synchronized(lock) {
            try {
                file.parentFile?.mkdirs()
                val temp = File(file.parentFile, "${file.name}.tmp")
                temp.writeText(json)
                if (!temp.renameTo(file)) {
                    file.delete()
                    if (!temp.renameTo(file)) throw IOException("Could not replace ${file.name}")
                }
            } catch (e: IOException) {
                Timber.w(e, "$TAG: Could not write artist credits")
            }
        }
    }

    fun clear() {
        synchronized(lock) { file.delete() }
    }

    private companion object {
        const val TAG = "JellyfinArtistCredits"
        const val FILE_NAME = "jellyfin_artist_credits.json"
    }
}
