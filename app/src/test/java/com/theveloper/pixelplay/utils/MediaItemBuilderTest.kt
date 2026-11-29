package com.theveloper.pixelplay.utils

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import org.junit.Test

class MediaItemBuilderTest {

    @Test
    fun shouldPreferDirectLocalFileUri_prefersDirectFileUriForLocalM4aMediaStoreItems() {
        val shouldPreferFile = MediaItemBuilder.shouldPreferDirectLocalFileUri(
            contentUriString = "content://media/external/audio/media/42",
            filePath = "/storage/emulated/0/Music/test-track.m4a",
            mimeType = "audio/mp4"
        )

        assertThat(shouldPreferFile).isTrue()
    }

    @Test
    fun shouldPreferDirectLocalFileUri_keepsContentUriForFormatsThatAlreadySeekCorrectly() {
        val shouldPreferFile = MediaItemBuilder.shouldPreferDirectLocalFileUri(
            contentUriString = "content://media/external/audio/media/24",
            filePath = "/storage/emulated/0/Music/test-track.flac",
            mimeType = "audio/flac"
        )

        assertThat(shouldPreferFile).isFalse()
    }

    @Test
    fun shouldPreferDirectLocalFileUri_keepsCloudUrisUntouched() {
        val shouldPreferFile = MediaItemBuilder.shouldPreferDirectLocalFileUri(
            contentUriString = "telegram://123/456",
            filePath = "/storage/emulated/0/Download/cached-track.m4a",
            mimeType = "audio/mp4"
        )

        assertThat(shouldPreferFile).isFalse()
    }

    @Test
    fun playbackMimeType_clearsAmbiguousLocalM4aMimeType() {
        val playbackMimeType = MediaItemBuilder.playbackMimeType(
            contentUriString = "content://media/external/audio/media/42",
            filePath = "/storage/emulated/0/Music/test-track.m4a",
            mimeType = "audio/mp4"
        )

        assertThat(playbackMimeType).isNull()
    }

    @Test
    fun playbackMimeType_keepsNonMp4MimeTypeForLocalPlayback() {
        val playbackMimeType = MediaItemBuilder.playbackMimeType(
            contentUriString = "content://media/external/audio/media/84",
            filePath = "/storage/emulated/0/Music/test-track.flac",
            mimeType = "audio/flac"
        )

        assertThat(playbackMimeType).isEqualTo("audio/flac")
    }

    @Test
    fun resolveAutoAudioFormatBadgeResId_returnsHiResForHighSampleRate() {
        val hiResSong = Song.emptySong().copy(
            id = "1",
            path = "/storage/emulated/0/Music/studio.flac",
            mimeType = "audio/flac",
            sampleRate = 96_000
        )

        assertThat(MediaItemBuilder.resolveAutoAudioFormatBadgeResId(hiResSong))
            .isEqualTo(R.drawable.ic_auto_badge_hires)
    }

    @Test
    fun resolveAutoAudioFormatBadgeResId_returnsLosslessForCdQualityFlac() {
        val losslessSong = Song.emptySong().copy(
            id = "2",
            path = "/storage/emulated/0/Music/cd.flac",
            mimeType = "audio/flac",
            sampleRate = 44_100
        )

        assertThat(MediaItemBuilder.resolveAutoAudioFormatBadgeResId(losslessSong))
            .isEqualTo(R.drawable.ic_auto_badge_lossless)
    }

    @Test
    fun resolveAutoAudioFormatBadgeResId_returnsNullForLossyTrack() {
        val lossySong = Song.emptySong().copy(
            id = "3",
            path = "/storage/emulated/0/Music/track.mp3",
            mimeType = "audio/mpeg",
            sampleRate = 44_100
        )

        assertThat(MediaItemBuilder.resolveAutoAudioFormatBadgeResId(lossySong)).isNull()
    }

    @Test
    fun autoMediaExtensionsConstants_matchJetpackAndLegacyKeys() {
        assertThat(MediaItemBuilder.AUTO_EXTRA_SUBTITLE_LINK_MEDIA_ID)
            .isEqualTo("androidx.car.app.mediaextensions.KEY_SUBTITLE_LINK_MEDIA_ID")
        assertThat(MediaItemBuilder.AUTO_EXTRA_DESCRIPTION_LINK_MEDIA_ID)
            .isEqualTo("androidx.car.app.mediaextensions.KEY_DESCRIPTION_LINK_MEDIA_ID")
        assertThat(MediaItemBuilder.AUTO_EXTRA_CONTENT_FORMAT_LARGE_ICON_URI)
            .isEqualTo("androidx.car.app.mediaextensions.KEY_CONTENT_FORMAT_TINTABLE_LARGE_ICON_URI")
        assertThat(MediaItemBuilder.AUTO_EXTRA_CONTENT_FORMAT_SMALL_ICON_URI)
            .isEqualTo("androidx.car.app.mediaextensions.KEY_CONTENT_FORMAT_TINTABLE_SMALL_ICON_URI")
        assertThat(MediaItemBuilder.AUTO_EXTRA_LEGACY_SUBTITLE_LINK_MEDIA_ID)
            .isEqualTo("androidx.car.app.mediaextensions.extra.KEY_SUBTITLE_LINK_MEDIA_ID")
        assertThat(MediaItemBuilder.AUTO_EXTRA_LEGACY_DESCRIPTION_LINK_MEDIA_ID)
            .isEqualTo("androidx.car.app.mediaextensions.extra.KEY_DESCRIPTION_LINK_MEDIA_ID")
        assertThat(MediaItemBuilder.AUTO_EXTRA_LEGACY_CONTENT_FORMAT_LARGE_ICON_URI)
            .isEqualTo("androidx.car.app.mediaextensions.extra.KEY_CONTENT_FORMAT_TINTABLE_LARGE_ICON_URI")
        assertThat(MediaItemBuilder.AUTO_EXTRA_LEGACY_CONTENT_FORMAT_SMALL_ICON_URI)
            .isEqualTo("androidx.car.app.mediaextensions.extra.KEY_CONTENT_FORMAT_TINTABLE_SMALL_ICON_URI")
    }
}
