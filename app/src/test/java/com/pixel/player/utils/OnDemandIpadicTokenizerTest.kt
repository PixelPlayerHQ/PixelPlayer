package com.pixel.player.utils

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.RandomAccessFile
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class OnDemandIpadicTokenizerTest {

    @TempDir
    lateinit var dictionaryDir: File

    @Test
    fun `the dictionary is not fetched on a metered network or right after a failure`() {
        var metered = true
        var networkChecks = 0
        fun mayStart(nowMs: Long) = OnDemandIpadicTokenizer.mayStartDownload(nowMs) { networkChecks++; metered }
        OnDemandIpadicTokenizer.postponeDownload(-OnDemandIpadicTokenizer.RETRY_AFTER_FAILURE_MS)

        // Every line of a song asks; the network is looked at once.
        repeat(50) { assertThat(mayStart(0L)).isFalse() }
        assertThat(networkChecks).isEqualTo(1)

        metered = false
        val later = OnDemandIpadicTokenizer.RECHECK_NETWORK_MS
        assertThat(mayStart(later)).isTrue()

        OnDemandIpadicTokenizer.postponeDownload(later)
        assertThat(mayStart(later + OnDemandIpadicTokenizer.RETRY_AFTER_FAILURE_MS - 1)).isFalse()
        assertThat(mayStart(later + OnDemandIpadicTokenizer.RETRY_AFTER_FAILURE_MS)).isTrue()
    }

    @Test
    fun `a cut-off dictionary file is not ready`() {
        fun setSize(name: String, size: Long) = RandomAccessFile(File(dictionaryDir, name), "rw").use { it.setLength(size) }
        File(dictionaryDir, ".ready").writeText("1")
        OnDemandIpadicTokenizer.DICTIONARY_FILE_SIZES.forEach { (name, size) -> setSize(name, size) }
        assertThat(OnDemandIpadicTokenizer.isDictionaryReady(dictionaryDir)).isTrue()

        setSize("tokenInfoDictionary.bin", 4_096L)
        assertThat(OnDemandIpadicTokenizer.isDictionaryReady(dictionaryDir)).isFalse()
    }
}
