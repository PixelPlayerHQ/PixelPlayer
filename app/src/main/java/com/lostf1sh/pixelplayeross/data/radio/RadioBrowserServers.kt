package com.lostf1sh.pixelplayeross.data.radio

import java.util.Locale
import kotlin.random.Random

/**
 * Choosing a Radio Browser mirror, following https://api.radio-browser.info: look the servers up
 * from `all.api.radio-browser.info` (DNS, then the `/json/servers` list), talk to one picked at
 * random by its name, and move to another one when it fails.
 */
internal object RadioBrowserServers {
    const val DISCOVERY_HOST = "all.api.radio-browser.info"
    private const val API_DOMAIN_SUFFIX = ".api.radio-browser.info"

    /** Used only when both DNS and the servers list are unreachable. */
    val FALLBACK_HOSTS = listOf(
        "de1.api.radio-browser.info",
        "de2.api.radio-browser.info",
        "fi1.api.radio-browser.info",
    )

    /**
     * Mirror host names from DNS or `/json/servers`: lower case, without a trailing dot, only
     * names under `api.radio-browser.info` (a reverse lookup can return a provider's name), and
     * never the round-robin discovery name itself.
     */
    fun normalize(names: Iterable<String?>): List<String> =
        names.asSequence()
            .mapNotNull { it?.trim()?.trimEnd('.')?.lowercase(Locale.ROOT) }
            .filter { it.endsWith(API_DOMAIN_SUFFIX) && it != DISCOVERY_HOST }
            .filter { host -> host.all { it.isLetterOrDigit() || it == '.' || it == '-' } }
            .distinct()
            .toList()

    /**
     * Order in which to try [hosts]: the [current] mirror first while it works, so one session
     * keeps talking to one server; the others in random order; mirrors in [recentlyFailed] last,
     * so they are retried only when nothing else answers.
     */
    fun attemptOrder(
        hosts: List<String>,
        current: String?,
        recentlyFailed: Set<String>,
        random: Random,
    ): List<String> {
        val healthy = hosts.filter { it !in recentlyFailed }.shuffled(random)
        val failed = hosts.filter { it in recentlyFailed }.shuffled(random)
        val ordered = ArrayList<String>(hosts.size)
        if (current != null && current in healthy) ordered += current
        healthy.filterTo(ordered) { it != current }
        ordered += failed
        return ordered
    }
}
