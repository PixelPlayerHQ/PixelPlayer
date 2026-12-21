package com.lostf1sh.pixelplayeross.data.preferences

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AutoPlaySourceTest {

    @Test
    fun `storage keys round trip`() {
        listOf(AutoPlaySource.LastQueue, AutoPlaySource.ShuffleAll, AutoPlaySource.Playlist("42")).forEach { source ->
            assertThat(AutoPlaySource.fromStorageKey(source.storageKey)).isEqualTo(source)
        }
    }

    @Test
    fun `stored values from the original release keep their meaning`() {
        assertThat(AutoPlaySource.fromStorageKey("last")).isEqualTo(AutoPlaySource.LastQueue)
        assertThat(AutoPlaySource.fromStorageKey("shuffle_all")).isEqualTo(AutoPlaySource.ShuffleAll)
        assertThat(AutoPlaySource.fromStorageKey("playlist:abc")).isEqualTo(AutoPlaySource.Playlist("abc"))
    }

    @Test
    fun `missing unknown or empty playlist values resume the last queue`() {
        listOf(null, "", "shuffle", "playlist:", "playlist:  ").forEach { value ->
            assertThat(AutoPlaySource.fromStorageKey(value)).isEqualTo(AutoPlaySource.LastQueue)
        }
    }

    @Test
    fun `a playlist falls back to the saved queue and then the library`() {
        assertThat(AutoPlaySource.Playlist("p").fallbackChain()).containsExactly(
            AutoPlaySource.Playlist("p"),
            AutoPlaySource.LastQueue,
            AutoPlaySource.ShuffleAll
        ).inOrder()
    }

    @Test
    fun `with no saved queue the last queue source shuffles the library`() {
        assertThat(AutoPlaySource.LastQueue.fallbackChain())
            .containsExactly(AutoPlaySource.LastQueue, AutoPlaySource.ShuffleAll).inOrder()
        assertThat(AutoPlaySource.ShuffleAll.fallbackChain()).containsExactly(AutoPlaySource.ShuffleAll)
    }
}
