package com.lostf1sh.pixelplayeross.data.equalizer

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File
import java.util.zip.GZIPInputStream

class AutoEqProfileParserTest {

    @Test
    fun parsesProfilesAndTheirFilters() {
        val text = """
            #autoeq-profiles	v1
            Brand X1	oratory1990	over-ear	1	-6.2	L:105:5.5:0.70,P:1234:-2.1:1.23,H:10000:2.0:0.70
            Brand X1	crinacle	GRAS 43AG-7 over-ear	0	-4.0	P:50:1.0:0.50
        """.trimIndent()

        val entries = AutoEqProfileParser.parse(text.reader().buffered())

        assertThat(entries.map { it.id })
            .containsExactly("oratory1990/over-ear/Brand X1", "crinacle/GRAS 43AG-7 over-ear/Brand X1").inOrder()
        val profile = entries.first().toProfile()
        assertThat(profile.recommended).isTrue()
        assertThat(profile.preampDb).isEqualTo(-6.2)
        assertThat(profile.filters).containsExactly(
            ParametricFilter(ParametricFilterType.LOW_SHELF, 105.0, 5.5, 0.7),
            ParametricFilter(ParametricFilterType.PEAKING, 1_234.0, -2.1, 1.23),
            ParametricFilter(ParametricFilterType.HIGH_SHELF, 10_000.0, 2.0, 0.7),
        ).inOrder()
        assertThat(entries[1].recommended).isFalse()
    }

    @Test
    fun malformedLines_areRejected() {
        assertThrows<IllegalArgumentException> {
            AutoEqProfileParser.parse("name\tsource\trig\t1\t-6.0".reader().buffered())
        }
        assertThrows<IllegalArgumentException> { AutoEqProfileParser.parseFilters("X:100:1.0:1.0") }
    }

    @Test
    fun bundledAsset_parsesCompletelyWithUniqueIdsAndPlayableFilters() {
        val asset = listOf(
            File("src/main/assets/${AutoEqRepository.ASSET_PATH}"),
            File("app/src/main/assets/${AutoEqRepository.ASSET_PATH}"),
        ).firstOrNull { it.isFile } ?: error("AutoEq asset not found (cwd=${File(".").absolutePath})")

        val entries = GZIPInputStream(asset.inputStream()).bufferedReader().use(AutoEqProfileParser::parse)

        assertThat(entries.size).isGreaterThan(8_000)
        assertThat(entries.map { it.id }.toSet()).hasSize(entries.size)
        val profiles = entries.map { it.toProfile() }
        assertThat(profiles.all { p -> p.filters.isNotEmpty() && p.filters.all { it == it.sanitized() } }).isTrue()
        assertThat(profiles.all { it.preampDb <= 0.0 }).isTrue()
        val hd650 = profiles.single { it.name == "Sennheiser HD 650" && it.source == "oratory1990" }
        assertThat(hd650.recommended).isTrue()
        assertThat(hd650.filters).hasSize(10)
    }
}
