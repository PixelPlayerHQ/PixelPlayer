package com.lostf1sh.pixelplayeross.data.repository

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.database.LyricsDao
import com.lostf1sh.pixelplayeross.data.database.LyricsEntity
import com.lostf1sh.pixelplayeross.data.model.EmbeddedLyricsFallbackPolicy
import com.lostf1sh.pixelplayeross.data.model.LyricsResolution
import com.lostf1sh.pixelplayeross.data.model.LyricsSourcePreference
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.network.lyrics.LrcLibApiService
import com.lostf1sh.pixelplayeross.data.network.lyrics.LrcLibResponse
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.utils.EmbeddedLyricsIssueKind
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test

class LyricsRepositoryEmbeddedPolicyTest {

    private val brokenTtml =
        """<tt xmlns="http://www.w3.org/ns/ttml"><body><div></div></body></tt>"""

    private class Fixture(
        val repository: LyricsRepositoryImpl,
        val api: LrcLibApiService,
        val dao: LyricsDao
    )

    private fun fixture(
        embeddedFields: Map<String, Array<String>>?,
        remoteHit: Boolean = true,
        externalLyricsEnabled: Boolean = true
    ): Fixture {
        val api = mockk<LrcLibApiService>(relaxed = true)
        val dao = mockk<LyricsDao>(relaxed = true)
        coEvery { dao.getLyrics(any()) } returns null
        coEvery { api.getLyrics(any(), any(), any(), any()) } returns null
        coEvery { api.searchLyrics(any(), any(), any(), any()) } returns
            if (remoteHit) arrayOf(remoteResponse()) else emptyArray()

        val context = mockk<Context>(relaxed = true) {
            every { filesDir } returns Files.createTempDirectory("pixelplayer-lyrics-policy").toFile()
        }
        val preferences = mockk<UserPreferencesRepository> {
            every { externalLyricsEnabledFlow } returns flowOf(externalLyricsEnabled)
        }
        val repository = LyricsRepositoryImpl(
            context = context,
            lrcLibApiService = api,
            lyricsDao = dao,
            okHttpClient = mockk<OkHttpClient>(relaxed = true),
            userPreferencesRepository = preferences,
            cloudSongLyrics = mockk(relaxed = true)
        )
        repository.lyricFieldsReader = { embeddedFields }
        return Fixture(repository, api, dao)
    }

    private fun remoteResponse() = LrcLibResponse(
        id = 1,
        name = "Policy Song",
        artistName = "Policy Artist",
        albumName = "Album",
        duration = 180.0,
        plainLyrics = null,
        syncedLyrics = "[00:01.00]Online line"
    )

    private fun song(path: String = "") = Song(
        id = "501",
        title = "Policy Song",
        artist = "Policy Artist",
        artistId = 5L,
        album = "Album",
        albumId = 8L,
        path = path,
        contentUriString = "",
        albumArtUriString = null,
        duration = 180_000L,
        lyrics = null,
        mimeType = "audio/mp4",
        bitrate = 256_000,
        sampleRate = 44_100
    )

    private fun fields(vararg pairs: Pair<String, String>): Map<String, Array<String>> =
        pairs.groupBy({ it.first }, { it.second }).mapValues { it.value.toTypedArray() }

    private fun Fixture.assertNoNetwork() {
        coVerify(exactly = 0) { api.searchLyrics(any(), any(), any(), any()) }
        coVerify(exactly = 0) { api.getLyrics(any(), any(), any(), any()) }
    }

    @Test
    fun embeddedFirst_brokenEmbeddedWhileUndecided_asksInsteadOfGoingOnline() = runTest {
        val f = fixture(fields("TTML" to brokenTtml))

        val result = f.repository.resolveLyrics(
            song(path = "/music/Policy Song.m4a"),
            LyricsSourcePreference.EMBEDDED_FIRST,
            EmbeddedLyricsFallbackPolicy.ASK
        )

        val issue = (result as LyricsResolution.EmbeddedUnusable).issue
        assertThat(issue.kind).isEqualTo(EmbeddedLyricsIssueKind.PARSE_ERROR)
        assertThat(issue.formatLabel).isEqualTo("TTML")
        assertThat(issue.tagKey).isEqualTo("TTML")
        assertThat(issue.songId).isEqualTo("501")
        assertThat(issue.fileExtension).isEqualTo("m4a")
        f.assertNoNetwork()
    }

    @Test
    fun corruptedEmbedded_isReportedAsDamaged() = runTest {
        val garbage = "��\u0000��\u0001���\u0002ab��"
        val f = fixture(fields("LYRICS" to garbage))

        val result = f.repository.resolveLyrics(
            song(), LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        ) as LyricsResolution.EmbeddedUnusable

        assertThat(result.issue.kind).isEqualTo(EmbeddedLyricsIssueKind.CORRUPTED)
    }

    @Test
    fun goOnlineChoice_fallsBackToOnlineLyrics() = runTest {
        val f = fixture(fields("TTML" to brokenTtml))

        val result = f.repository.resolveLyrics(
            song(), LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.GO_ONLINE
        ) as LyricsResolution.Found

        assertThat(result.lyrics.areFromRemote).isTrue()
    }

    @Test
    fun keepEmbeddedChoice_staysOfflineAndFindsNothing() = runTest {
        val f = fixture(fields("TTML" to brokenTtml))

        val result = f.repository.resolveLyrics(
            song(), LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.KEEP_EMBEDDED
        )

        assertThat(result).isEqualTo(LyricsResolution.NotFound)
        f.assertNoNetwork()
    }

    @Test
    fun getLyrics_keepsItsOldBehaviourOfGoingOnlineWhenEmbeddedIsBroken() = runTest {
        val f = fixture(fields("TTML" to brokenTtml))

        val lyrics = f.repository.getLyrics(song(), LyricsSourcePreference.EMBEDDED_FIRST)

        assertThat(lyrics!!.areFromRemote).isTrue()
    }

    @Test
    fun lrcFileNextToTheSong_answersWithoutAskingOrGoingOnline() = runTest {
        val musicDir = Files.createTempDirectory("pixelplayer-policy-music").toFile()
        File(musicDir, "Policy Song.lrc").writeText("[00:01.00]From the lrc file")
        val f = fixture(fields("TTML" to brokenTtml))

        val result = f.repository.resolveLyrics(
            song(path = File(musicDir, "Policy Song.m4a").path),
            LyricsSourcePreference.EMBEDDED_FIRST,
            EmbeddedLyricsFallbackPolicy.ASK
        ) as LyricsResolution.Found

        assertThat(result.lyrics.synced!!.single().line).isEqualTo("From the lrc file")
        f.assertNoNetwork()
    }

    @Test
    fun readableEmbedded_neverPromptsAndNeverGoesOnline() = runTest {
        val f = fixture(fields("LYRICS:ENG" to "[00:01.00]Embedded line"))

        val result = f.repository.resolveLyrics(
            song(), LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        ) as LyricsResolution.Found

        assertThat(result.lyrics.areFromRemote).isFalse()
        assertThat(result.lyrics.synced!!.first().line).isEqualTo("Embedded line")
        f.assertNoNetwork()
    }

    @Test
    fun songWithNoEmbeddedLyrics_goesOnlineWithoutAsking() = runTest {
        val f = fixture(fields("TITLE" to "Policy Song"))

        val result = f.repository.resolveLyrics(
            song(), LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        ) as LyricsResolution.Found

        assertThat(result.lyrics.areFromRemote).isTrue()
    }

    @Test
    fun unreadableFile_isNotMistakenForBrokenLyrics() = runTest {
        // null = no reader could open the tag at all. That says nothing about the lyrics.
        val f = fixture(embeddedFields = null)

        val result = f.repository.resolveLyrics(
            song(), LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        )

        assertThat(result).isInstanceOf(LyricsResolution.Found::class.java)
    }

    @Test
    fun headerOnlyLrcTag_isTreatedAsNoLyricsRatherThanBroken() = runTest {
        val f = fixture(fields("LYRICS" to "[ti:Policy Song]\n[ar:Policy Artist]"))

        val result = f.repository.resolveLyrics(
            song(), LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        )

        assertThat(result).isNotInstanceOf(LyricsResolution.EmbeddedUnusable::class.java)
    }

    @Test
    fun onlineFirst_brokenEmbeddedIsNeverAskedAbout() = runTest {
        val f = fixture(fields("TTML" to brokenTtml), remoteHit = false)

        val result = f.repository.resolveLyrics(
            song(), LyricsSourcePreference.API_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        )

        // The user already chose online-first; there is no online lookup to ask permission for.
        assertThat(result).isEqualTo(LyricsResolution.NotFound)
    }

    @Test
    fun onlineLyricsTurnedOff_brokenEmbeddedIsNeverAskedAbout() = runTest {
        val f = fixture(fields("TTML" to brokenTtml), externalLyricsEnabled = false)

        val result = f.repository.resolveLyrics(
            song(), LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        )

        assertThat(result).isEqualTo(LyricsResolution.NotFound)
        f.assertNoNetwork()
    }

    @Test
    fun brokenEmbeddedWithLyricsAlreadyStored_usesThemWithoutAsking() = runTest {
        val f = fixture(fields("TTML" to brokenTtml))
        coEvery { f.dao.getLyrics(501L) } returns LyricsEntity(
            songId = 501L,
            content = "[00:01.00]Fetched earlier",
            isSynced = true,
            source = "remote"
        )

        val result = f.repository.resolveLyrics(
            song(), LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
        ) as LyricsResolution.Found

        assertThat(result.lyrics.synced!!.first().line).isEqualTo("Fetched earlier")
        f.assertNoNetwork()
    }
}
