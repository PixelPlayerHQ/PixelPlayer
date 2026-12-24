package com.pixel.player.data.service.player

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CloudPlaybackUriResolverTest {
    @Test
    fun `canonical jellyfin extra replaces a stale offline file uri`() {
        assertThat(
            selectCanonicalCloudPlaybackUri(
                playerUri = "file:///deleted/offline.flac",
                originalContentUri = "jellyfin://song-42",
            )
        ).isEqualTo("jellyfin://song-42")
    }

    @Test
    fun `canonical navidrome extra replaces an ephemeral proxy uri`() {
        assertThat(
            selectCanonicalCloudPlaybackUri(
                playerUri = "http://127.0.0.1:54321/stream",
                originalContentUri = "navidrome://song-42",
            )
        ).isEqualTo("navidrome://song-42")
    }

    @Test
    fun `local files remain local without a supported cloud extra`() {
        assertThat(
            selectCanonicalCloudPlaybackUri(
                playerUri = "file:///music/local.flac",
                originalContentUri = "https://example.test/not-a-provider-id",
            )
        ).isEqualTo("file:///music/local.flac")
    }
}
