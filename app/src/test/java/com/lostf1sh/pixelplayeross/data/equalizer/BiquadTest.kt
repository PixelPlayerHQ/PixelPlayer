package com.lostf1sh.pixelplayeross.data.equalizer

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

class BiquadTest {

    @Test
    fun peaking_matchesTheCookbookCoefficients() {
        assertCoefficients(
            Biquad.PEAKING, 48_000, 1_000.0, 6.0, 1.41,
            doubleArrayOf(1.0315779106167673, -1.9199761435975966, 0.9049656314387664, -1.9199761435975966, 0.9365435420555338),
        )
    }

    @Test
    fun lowShelf_matchesTheCookbookCoefficients() {
        assertCoefficients(
            Biquad.LOW_SHELF, 44_100, 105.0, 5.5, 0.7,
            doubleArrayOf(1.0034022115531656, -1.981689876083205, 0.9785920447328773, -1.9817612708272148, 0.9819228615420329),
        )
    }

    @Test
    fun highShelf_matchesTheCookbookCoefficients() {
        assertCoefficients(
            Biquad.HIGH_SHELF, 48_000, 10_000.0, -4.0, 0.7,
            doubleArrayOf(0.7668481478633554, -0.13356775588298042, 0.1319662665886257, -0.4354844076065548, 0.2007310661755554),
        )
    }

    @Test
    fun peaking_hasItsFullGainAtTheCentreAndNoneFarAway() {
        val c = design(Biquad.PEAKING, 48_000, 2_000.0, -7.5, 4.0)

        assertThat(gainDb(c, 48_000, 2_000.0)).isWithin(1e-9).of(-7.5)
        assertThat(gainDb(c, 48_000, 20.0)).isWithin(0.01).of(0.0)
    }

    @Test
    fun shelves_reachTheirGainOnTheirSideAndHalfOfItAtTheCorner() {
        val low = design(Biquad.LOW_SHELF, 48_000, 200.0, 9.0, 0.707)
        val high = design(Biquad.HIGH_SHELF, 48_000, 4_000.0, 9.0, 0.707)

        assertThat(gainDb(low, 48_000, 1e-6)).isWithin(1e-6).of(9.0)
        assertThat(gainDb(low, 48_000, 200.0)).isWithin(1e-9).of(4.5)
        assertThat(gainDb(low, 48_000, 24_000.0)).isWithin(1e-6).of(0.0)
        assertThat(gainDb(high, 48_000, 24_000.0)).isWithin(1e-6).of(9.0)
        assertThat(gainDb(high, 48_000, 4_000.0)).isWithin(1e-9).of(4.5)
        assertThat(gainDb(high, 48_000, 1e-6)).isWithin(1e-6).of(0.0)
    }

    @Test
    fun zeroGain_isTheIdentityForEveryType() {
        for (type in listOf(Biquad.PEAKING, Biquad.LOW_SHELF, Biquad.HIGH_SHELF)) {
            assertThat(design(type, 48_000, 500.0, 0.0, 1.0).toList()).containsExactly(1.0, 0.0, 0.0, 0.0, 0.0).inOrder()
        }
    }

    @Test
    fun parametricResponse_addsFiltersAndPreamp() {
        val filters = listOf(
            ParametricFilter(ParametricFilterType.PEAKING, 1_000.0, 6.0, 2.0),
            ParametricFilter(ParametricFilterType.PEAKING, 1_000.0, -2.0, 2.0),
        )

        val response = parametricResponseDb(filters, preampDb = -3.0, frequenciesHz = doubleArrayOf(1_000.0))

        assertThat(response.single()).isWithin(1e-9).of(1.0)
    }

    private fun assertCoefficients(type: Int, rate: Int, hz: Double, gainDb: Double, q: Double, expected: DoubleArray) {
        val actual = design(type, rate, hz, gainDb, q)
        expected.forEachIndexed { i, value -> assertThat(actual[i]).isWithin(1e-12).of(value) }
    }

    private fun design(type: Int, rate: Int, hz: Double, gainDb: Double, q: Double): DoubleArray =
        DoubleArray(5).also { Biquad.design(type, rate, hz, gainDb, q, it, 0) }

    private fun gainDb(c: DoubleArray, rate: Int, hz: Double): Double {
        val w = 2 * PI * hz / rate
        return 10 * log10(Biquad.powerGain(c, 0, cos(w), sin(w), cos(2 * w), sin(2 * w)))
    }
}
