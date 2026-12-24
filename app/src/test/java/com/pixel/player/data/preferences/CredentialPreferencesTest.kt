package com.pixel.player.data.preferences

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.CharConversionException
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStoreException
import java.security.ProviderException
import javax.crypto.AEADBadTagException

class CredentialPreferencesTest {

    private var opened = 0
    private var setAside = 0

    /** Opens a file whose first attempts fail with [failures], one after the other. */
    private fun open(vararg failures: Exception): String = openOrReplace(
        attempts = 3,
        retryDelayMs = 0L,
        setAside = { setAside++ }
    ) {
        failures.getOrNull(opened++)?.let { throw it }
        "file"
    }

    @Test
    fun `a Keystore that fails for a moment keeps the file`() {
        assertThat(open(ProviderException("busy"), KeyStoreException("busy"))).isEqualTo("file")

        assertThat(setAside).isEqualTo(0)
    }

    @Test
    fun `a failure that says nothing about the file keeps it, however often it comes`() {
        listOf(
            GeneralSecurityException("no key", KeyStoreException("busy")),
            IOException("read failed"),
            IOException(ProviderException("busy"))
        ).forEach { failure ->
            opened = 0

            assertThat(assertThrows<Exception> { open(failure, failure, failure) }).isSameInstanceAs(failure)

            assertThat(opened).isEqualTo(3)
            assertThat(setAside).isEqualTo(0)
        }
    }

    @Test
    fun `a file that can't be read with its key is set aside for a new one`() {
        listOf(
            AEADBadTagException("wrong key"),
            GeneralSecurityException("invalid keyset, corrupted key material"),
            CharConversionException("not hexadecimal"),
            KeysetParseException()
        ).forEach { failure ->
            opened = 0
            setAside = 0

            assertThat(open(failure, failure, failure)).isEqualTo("file")

            assertThat(setAside).isEqualTo(1)
        }
    }

    /** Tink's parse error, a class of its own. */
    private class KeysetParseException : IOException("Protocol message contained an invalid tag (zero).")
}
