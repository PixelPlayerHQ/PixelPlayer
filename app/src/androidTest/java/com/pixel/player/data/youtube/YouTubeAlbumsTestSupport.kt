package com.pixel.player.data.youtube

import com.pixel.player.data.database.PixelPlayerDatabase
import com.pixel.player.data.preferences.MixExclusions
import com.pixel.player.data.preferences.MixPreferences
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.worker.LocalSongStore
import com.pixel.player.data.youtube.library.YouTubeAlbums
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf

/** Settings that name no song and no album. */
internal fun settingsWithoutSongs(): UserPreferencesRepository = mockk(relaxed = true) {
    every { homePinsFlow } returns flowOf(emptyList())
    coEvery { getLastPlaybackQueueSnapshotOnce() } returns null
}

internal fun youTubeAlbumsOf(
    database: PixelPlayerDatabase,
    settings: UserPreferencesRepository = settingsWithoutSongs(),
    mixes: MixPreferences = mockk(relaxed = true) { coEvery { mixExclusions() } returns MixExclusions() }
) = YouTubeAlbums(database, { settings }, { mixes })

internal fun localSongStoreOf(
    database: PixelPlayerDatabase,
    albums: YouTubeAlbums = youTubeAlbumsOf(database)
) = LocalSongStore(database) { albums }
