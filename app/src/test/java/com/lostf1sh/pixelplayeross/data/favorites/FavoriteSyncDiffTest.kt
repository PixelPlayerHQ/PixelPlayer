package com.lostf1sh.pixelplayeross.data.favorites

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class FavoriteSyncDiffTest {

    @Test
    fun `initial merge keeps both sides and ignores ids outside the library`() {
        val diff = computeFavoriteSyncDiff(
            knownIds = setOf("a", "b", "c", "d"),
            localFavorites = setOf("a", "b"),
            remoteFavorites = setOf("b", "c", "outside-library"),
            baseline = null
        )

        assertThat(diff.addLocally).containsExactly("c")
        assertThat(diff.removeLocally).isEmpty()
        assertThat(diff.addRemotely).containsExactly("a")
        assertThat(diff.removeRemotely).isEmpty()
        assertThat(diff.resultingFavorites).containsExactly("a", "b", "c")
    }

    @Test
    fun `subsequent 3-way sync propagates remote and local additions and removals`() {
        val diff = computeFavoriteSyncDiff(
            knownIds = setOf("keep", "rem-add", "rem-del", "loc-add", "loc-del"),
            localFavorites = setOf("keep", "rem-del", "loc-add"),
            remoteFavorites = setOf("keep", "rem-add", "loc-del"),
            baseline = setOf("keep", "rem-del", "loc-del")
        )

        assertThat(diff.addLocally).containsExactly("rem-add")
        assertThat(diff.removeLocally).containsExactly("rem-del")
        assertThat(diff.addRemotely).containsExactly("loc-add")
        assertThat(diff.removeRemotely).containsExactly("loc-del")
        assertThat(diff.resultingFavorites).containsExactly("keep", "rem-add", "loc-add")
    }

    @Test
    fun `protected pending ids are not overwritten by remote state`() {
        val diff = computeFavoriteSyncDiff(
            knownIds = setOf("offline-add", "normal-del"),
            localFavorites = setOf("offline-add", "normal-del"),
            remoteFavorites = emptySet(),
            baseline = setOf("offline-add", "normal-del"),
            protectedPendingIds = setOf("offline-add")
        )

        assertThat(diff.removeLocally).containsExactly("normal-del")
        assertThat(diff.resultingFavorites).containsExactly("offline-add")
    }

    @Test
    fun `a pending unlike survives a server that still has the star`() {
        val diff = computeFavoriteSyncDiff(
            knownIds = setOf("s1"),
            localFavorites = emptySet(),
            remoteFavorites = setOf("s1"),
            baseline = setOf("s1"),
            protectedPendingIds = setOf("s1")
        )

        assertThat(diff.addLocally).isEmpty()
        assertThat(diff.removeRemotely).isEmpty()
        assertThat(diff.resultingFavorites).isEmpty()
    }

    @Test
    fun `first link using server stars replaces local likes of the server's songs only`() {
        val diff = computeFavoriteSyncDiff(
            knownIds = setOf("both", "app-only", "server-only"),
            localFavorites = setOf("both", "app-only", "other-source"),
            remoteFavorites = setOf("both", "server-only", "not-in-library"),
            baseline = null,
            firstLinkMode = FavoriteFirstLinkMode.SERVER
        )

        assertThat(diff.addLocally).containsExactly("server-only")
        assertThat(diff.removeLocally).containsExactly("app-only")
        assertThat(diff.addRemotely).isEmpty()
        assertThat(diff.removeRemotely).isEmpty()
        assertThat(diff.resultingFavorites).containsExactly("both", "server-only")
    }

    @Test
    fun `first link keeping app likes stars and unstars on the server only`() {
        val diff = computeFavoriteSyncDiff(
            knownIds = setOf("both", "app-only", "server-only"),
            localFavorites = setOf("both", "app-only"),
            remoteFavorites = setOf("both", "server-only", "not-in-library"),
            baseline = null,
            firstLinkMode = FavoriteFirstLinkMode.APP
        )

        assertThat(diff.addLocally).isEmpty()
        assertThat(diff.removeLocally).isEmpty()
        assertThat(diff.addRemotely).containsExactly("app-only")
        assertThat(diff.removeRemotely).containsExactly("server-only")
        assertThat(diff.resultingFavorites).containsExactly("both", "app-only")
    }

    @Test
    fun `first link leaves protected ids alone in every mode`() {
        FavoriteFirstLinkMode.entries.forEach { mode ->
            val diff = computeFavoriteSyncDiff(
                knownIds = setOf("app-only", "server-only"),
                localFavorites = setOf("app-only"),
                remoteFavorites = setOf("server-only"),
                baseline = null,
                protectedPendingIds = setOf("app-only", "server-only"),
                firstLinkMode = mode
            )

            assertThat(diff.addLocally).isEmpty()
            assertThat(diff.removeLocally).isEmpty()
            assertThat(diff.addRemotely).isEmpty()
            assertThat(diff.removeRemotely).isEmpty()
        }
    }

    @Test
    fun `baseline wins over the first-link mode`() {
        val diff = computeFavoriteSyncDiff(
            knownIds = setOf("s1", "s2"),
            localFavorites = setOf("s1"),
            remoteFavorites = setOf("s2"),
            baseline = setOf("s1", "s2"),
            firstLinkMode = FavoriteFirstLinkMode.APP
        )

        // Unliked locally (s2) and unstarred remotely (s1) since the last sync: both removals win.
        assertThat(diff.removeRemotely).containsExactly("s2")
        assertThat(diff.removeLocally).containsExactly("s1")
        assertThat(diff.resultingFavorites).isEmpty()
    }
}
