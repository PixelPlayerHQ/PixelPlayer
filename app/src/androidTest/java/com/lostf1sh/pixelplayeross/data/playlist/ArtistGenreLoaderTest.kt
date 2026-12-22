package com.lostf1sh.pixelplayeross.data.playlist

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.playlist.nlp.NlpText
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Loads the genre table from the installed APK. The loader turns a missing asset into an empty
 * table, so only the packaged app shows whether the build kept the file under the expected name.
 */
@RunWith(AndroidJUnit4::class)
class ArtistGenreLoaderTest {

    @Test
    fun loadsGenresFromThePackagedAsset() {
        val artist = NlpText.normalize("Metallica").trim()
        val loader = ArtistGenreLoader(InstrumentationRegistry.getInstrumentation().targetContext)

        assertThat(loader.load(setOf(artist)).genreFor(artist)).isNotNull()
    }
}
