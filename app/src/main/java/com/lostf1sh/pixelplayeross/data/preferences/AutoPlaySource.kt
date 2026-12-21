package com.lostf1sh.pixelplayeross.data.preferences

/**
 * What Bluetooth auto play and the Play music Quick Settings tile start. Stored as a single
 * string: [LastQueue.storageKey], [ShuffleAll.storageKey] or `playlist:<id>`.
 */
sealed interface AutoPlaySource {
    val storageKey: String

    /** Resume the queue that was playing, restoring the saved one after a cold start. */
    data object LastQueue : AutoPlaySource {
        override val storageKey = "last"
    }

    /** Shuffle a random sample of the library. */
    data object ShuffleAll : AutoPlaySource {
        override val storageKey = "shuffle_all"
    }

    data class Playlist(val playlistId: String) : AutoPlaySource {
        override val storageKey: String get() = PLAYLIST_PREFIX + playlistId
    }

    /**
     * Sources to try in order: this one, then the saved queue, then the library, so an auto
     * play never silently does nothing (a deleted playlist, a fresh install with no queue).
     */
    fun fallbackChain(): List<AutoPlaySource> = when (this) {
        LastQueue -> listOf(LastQueue, ShuffleAll)
        ShuffleAll -> listOf(ShuffleAll)
        is Playlist -> listOf(this, LastQueue, ShuffleAll)
    }

    companion object {
        const val PLAYLIST_PREFIX = "playlist:"
        val DEFAULT: AutoPlaySource = LastQueue

        fun fromStorageKey(value: String?): AutoPlaySource = when {
            value == ShuffleAll.storageKey -> ShuffleAll
            value != null && value.startsWith(PLAYLIST_PREFIX) ->
                value.removePrefix(PLAYLIST_PREFIX).takeIf { it.isNotBlank() }?.let(::Playlist) ?: DEFAULT
            else -> DEFAULT
        }
    }
}
