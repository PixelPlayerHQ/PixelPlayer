package com.lostf1sh.pixelplayeross.data.radio

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.random.Random

class RadioBrowserServersTest {

    @Test
    fun `discovered names keep only distinct radio browser mirrors`() {
        val names = listOf(
            "de1.api.radio-browser.info.",
            "DE1.API.RADIO-BROWSER.INFO",
            "fi1.api.radio-browser.info",
            "all.api.radio-browser.info",
            "static.88-198-12-34.clients.your-server.de",
            "evil.example/api.radio-browser.info",
            null,
            " ",
        )

        assertThat(RadioBrowserServers.normalize(names))
            .containsExactly("de1.api.radio-browser.info", "fi1.api.radio-browser.info")
            .inOrder()
    }

    @Test
    fun `the working mirror is tried first and failed mirrors last`() {
        val hosts = listOf("a.api.radio-browser.info", "b.api.radio-browser.info", "c.api.radio-browser.info", "d.api.radio-browser.info")

        repeat(20) { seed ->
            val order = RadioBrowserServers.attemptOrder(
                hosts = hosts,
                current = "c.api.radio-browser.info",
                recentlyFailed = setOf("a.api.radio-browser.info"),
                random = Random(seed),
            )

            assertThat(order).containsExactlyElementsIn(hosts)
            assertThat(order.first()).isEqualTo("c.api.radio-browser.info")
            assertThat(order.last()).isEqualTo("a.api.radio-browser.info")
        }
    }

    @Test
    fun `a failed current mirror loses its place`() {
        val hosts = listOf("a.api.radio-browser.info", "b.api.radio-browser.info")

        val order = RadioBrowserServers.attemptOrder(
            hosts = hosts,
            current = "a.api.radio-browser.info",
            recentlyFailed = setOf("a.api.radio-browser.info"),
            random = Random(1),
        )

        assertThat(order).containsExactly("b.api.radio-browser.info", "a.api.radio-browser.info").inOrder()
    }

    @Test
    fun `without a working mirror the load is spread randomly and every mirror is still tried`() {
        val hosts = RadioBrowserServers.FALLBACK_HOSTS
        val allFailed = hosts.toSet()

        val firstChoices = (0 until 50).map { seed ->
            RadioBrowserServers.attemptOrder(hosts, current = null, recentlyFailed = emptySet(), random = Random(seed)).first()
        }.toSet()
        val whenAllFailed = RadioBrowserServers.attemptOrder(hosts, current = null, recentlyFailed = allFailed, random = Random(3))

        assertThat(firstChoices).containsExactlyElementsIn(hosts)
        assertThat(whenAllFailed).containsExactlyElementsIn(hosts)
    }
}
