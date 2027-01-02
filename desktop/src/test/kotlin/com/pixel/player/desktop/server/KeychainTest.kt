package com.pixel.player.desktop.server

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

class KeychainTest {
    /** Not the one of the app. What the test makes, it takes away again. */
    private val keychain = Keychain("com.pixel.player.desktop.test")
    private val accounts = listOf("test-${ProcessHandle.current().pid()}-a", "test-${ProcessHandle.current().pid()}-ş é")

    @AfterEach
    fun cleanUp() = accounts.forEach(keychain::remove)

    @Test
    fun `keeps a secret per account until it is removed`() {
        val (a, b) = accounts
        assertThat(keychain.load(a)).isNull()
        assertThat(keychain.store(a, "PixelPlayer test", "päss wörd 🎵")).isTrue()
        assertThat(keychain.store(b, "PixelPlayer test", "other")).isTrue()
        assertThat(keychain.store(a, "PixelPlayer test", "changed")).isTrue()
        assertThat(keychain.load(a)).isEqualTo("changed")
        assertThat(keychain.load(b)).isEqualTo("other")

        keychain.remove(a)
        keychain.remove(a)
        assertThat(keychain.load(a)).isNull()
        assertThat(keychain.load(b)).isEqualTo("other")
    }
}
