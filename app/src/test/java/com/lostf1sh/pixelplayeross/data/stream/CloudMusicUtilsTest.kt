package com.lostf1sh.pixelplayeross.data.stream

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CloudMusicUtilsTest {

    @Test
    fun `normalizeDiscNumber keeps positive disc numbers`() {
        assertThat(CloudMusicUtils.normalizeDiscNumber(1)).isEqualTo(1)
        assertThat(CloudMusicUtils.normalizeDiscNumber(2)).isEqualTo(2)
    }

    @Test
    fun `normalizeDiscNumber treats zero and negative discs as missing`() {
        assertThat(CloudMusicUtils.normalizeDiscNumber(0)).isNull()
        assertThat(CloudMusicUtils.normalizeDiscNumber(-1)).isNull()
    }

    @Test
    fun `parseArtistNames preserves protected band names and splits word delimiters`() {
        assertThat(CloudMusicUtils.parseArtistNames("AC/DC")).containsExactly("AC/DC")
        assertThat(CloudMusicUtils.parseArtistNames("Tyler, The Creator")).containsExactly("Tyler, The Creator")
        assertThat(CloudMusicUtils.parseArtistNames("Earth, Wind & Fire")).containsExactly("Earth, Wind & Fire")
        assertThat(CloudMusicUtils.parseArtistNames("Simon & Garfunkel")).containsExactly("Simon & Garfunkel")
        assertThat(CloudMusicUtils.parseArtistNames("1tbsp feat. Beaks")).containsExactly("1tbsp", "Beaks").inOrder()
        assertThat(CloudMusicUtils.parseArtistNames("Marshmello x Bastille")).containsExactly("Marshmello", "Bastille").inOrder()
        assertThat(CloudMusicUtils.parseArtistNames("Artist A、Artist B")).containsExactly("Artist A", "Artist B").inOrder()
    }

    @Test
    fun `resolveAlbumArtistGroupName groups word-delimited credits under first artist without breaking band names`() {
        assertThat(
            CloudMusicUtils.resolveAlbumArtistGroupName("1tbsp feat. Beaks", listOf("1tbsp", "Beaks"), "1tbsp")
        ).isEqualTo("1tbsp")
        assertThat(
            CloudMusicUtils.resolveAlbumArtistGroupName("Marshmello x Bastille", listOf("Marshmello", "Bastille"), "Marshmello")
        ).isEqualTo("Marshmello")
        assertThat(
            CloudMusicUtils.resolveAlbumArtistGroupName("AC/DC", listOf("AC/DC"), "AC/DC")
        ).isEqualTo("AC/DC")
        assertThat(
            CloudMusicUtils.resolveAlbumArtistGroupName("Tyler, The Creator", listOf("Tyler, The Creator"), "Tyler, The Creator")
        ).isEqualTo("Tyler, The Creator")
        assertThat(
            CloudMusicUtils.resolveAlbumArtistGroupName("Earth, Wind & Fire", listOf("Earth, Wind & Fire"), "Earth, Wind & Fire")
        ).isEqualTo("Earth, Wind & Fire")
        assertThat(
            CloudMusicUtils.resolveAlbumArtistGroupName("<unknown>", listOf("Primary"), "Primary")
        ).isEqualTo("Primary")
    }
}
