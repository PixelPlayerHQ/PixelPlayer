package com.pixel.player.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The user's own order of the Liked list. */
@RunWith(AndroidJUnit4::class)
class FavoritesDaoTest {

    private lateinit var database: PixelPlayerDatabase
    private lateinit var dao: FavoritesDao

    @Before
    fun setUp() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .allowMainThreadQueries()
            .build()
        dao = database.favoritesDao()
        listOf(1L, 2L, 3L, 4L).forEach { like(it, at = it) }
    }

    @After
    fun tearDown() = database.close()

    private suspend fun like(songId: Long, at: Long) = dao.setFavorite(FavoritesEntity(songId, timestamp = at))

    private suspend fun order() = dao.observeCustomOrder().first()

    @Test
    fun songsWithoutAPlaceComeFirstLastLikedFirst(): Unit = runBlocking {
        assertThat(order()).containsExactly(4L, 3L, 2L, 1L).inOrder()

        dao.saveCustomOrder(listOf(2L, 4L, 1L, 3L))
        like(5L, at = 5L)
        like(6L, at = 6L)

        assertThat(order()).containsExactly(6L, 5L, 2L, 4L, 1L, 3L).inOrder()
    }

    @Test
    fun aSongLikedAgainIsBackInItsPlace(): Unit = runBlocking {
        dao.saveCustomOrder(listOf(2L, 4L, 1L, 3L))

        dao.removeFavorite(4L)
        assertThat(order()).containsExactly(2L, 1L, 3L).inOrder()
        assertThat(dao.isFavorite(4L)).isFalse()
        assertThat(dao.getFavoriteSongIdsOnce()).doesNotContain(4L)

        // Its place also moves along with a reorder made meanwhile.
        dao.saveCustomOrder(listOf(3L, 2L, 1L))
        like(4L, at = 9L)
        assertThat(order()).containsExactly(3L, 4L, 2L, 1L).inOrder()
    }

    @Test
    fun aSongWithoutAPlaceLeavesNothingBehind(): Unit = runBlocking {
        dao.applyFavoriteChanges(adds = emptyList(), removes = listOf(1L, 2L))

        assertThat(dao.getAllFavoritesOnce().map { it.songId }).containsExactly(3L, 4L)
    }

    @Test
    fun songsTheUserDidNotSeeKeepTheirPlace(): Unit = runBlocking {
        dao.saveCustomOrder(listOf(1L, 2L, 3L, 4L))

        dao.saveCustomOrder(listOf(4L, 3L, 1L))

        assertThat(order()).containsExactly(4L, 2L, 3L, 1L).inOrder()
    }
}
