package com.pixel.player.data.repository

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsOrigin
import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.LyricsResolution
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.utils.EmbeddedLyricsIssueKind
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class LyricsRepositoryEmbeddedPolicyTest {

    private val brokenTtml =
        """<tt xmlns="http://www.w3.org/ns/ttml"><body><div></div></body></tt>"""

    private class Fixture(
        val repository: LyricsRepositoryImpl,
        val lrcLib: FakeLrcLib,
        val dao: FakeLyricsDao
    )

    private fun fixture(
        embeddedFields: Map<String, Array<String>>?,
        remoteHit: Boolean = true,
        externalLyricsEnabled: Boolean = true
    ): Fixture {
        val lrcLib = FakeLrcLib {
            if (remoteHit) {
                listOf(lrcLibRecord("Policy Song", "Policy Artist", syncedLyrics = "[00:01.00]Online line"))
            } else {
                emptyList()
            }
        }
        val dao = FakeLyricsDao()
        val repository = lyricsRepository(
            dao = dao,
            lrcLib = lrcLib,
            preferences = lyricsPreferences(externalLyricsEnabled),
            tagFields = embeddedFields
        )
        return Fixture(repository, lrcLib, dao)
    }

    private fun song(path: String = "") = lyricsSong("501", "Policy Song", "Policy Artist", path = path)

    private fun fields(vararg pairs: Pair<String, String>): Map<String, Array<String>> =
        pairs.groupBy({ it.first }, { it.second }).mapValues { it.value.toTypedArray() }

    private fun Fixture.assertNoNetwork() {
        assertThat(lrcLib.queries).isEmpty()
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
        // A download can have the lyrics its server sent while it was still streamed.
        for (origin in listOf(LyricsOrigin.REMOTE, LyricsOrigin.SERVER)) {
            val f = fixture(fields("TTML" to brokenTtml))
            f.dao.rows[501L] = LyricsEntity(501L, "[00:01.00]Fetched earlier", isSynced = true, source = origin)

            val result = f.repository.resolveLyrics(
                song(), LyricsSourcePreference.EMBEDDED_FIRST, EmbeddedLyricsFallbackPolicy.ASK
            ) as LyricsResolution.Found

            assertThat(result.lyrics.synced!!.first().line).isEqualTo("Fetched earlier")
            f.assertNoNetwork()
        }
    }
}
