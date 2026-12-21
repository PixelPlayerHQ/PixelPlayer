package com.lostf1sh.pixelplayeross.presentation.recap

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.stats.RecapCadence
import com.lostf1sh.pixelplayeross.data.stats.RecapPeriod
import com.lostf1sh.pixelplayeross.data.stats.RecapPeriodTotal
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Test

class RecapScheduleTest {

    private val enough = TimeUnit.HOURS.toMillis(5)
    private val tooLittle = TimeUnit.MINUTES.toMillis(29)

    private fun year(year: Int) = RecapPeriod.Year(year)
    private fun month(year: Int, month: Int) = RecapPeriod.Month(year, month)

    @Test
    fun `yearly home card runs from december first to january fifteenth`() {
        fun card(date: LocalDate) = RecapSchedule.homeCardPeriod(RecapCadence.YEARLY, date)

        assertThat(card(LocalDate.of(2026, 11, 30))).isNull()
        assertThat(card(LocalDate.of(2026, 12, 1))).isEqualTo(year(2026))
        assertThat(card(LocalDate.of(2026, 12, 31))).isEqualTo(year(2026))
        assertThat(card(LocalDate.of(2027, 1, 1))).isEqualTo(year(2026))
        assertThat(card(LocalDate.of(2027, 1, 15))).isEqualTo(year(2026))
        assertThat(card(LocalDate.of(2027, 1, 16))).isNull()
        assertThat(card(LocalDate.of(2026, 10, 23))).isNull()
    }

    @Test
    fun `monthly home card offers the month that just ended for the first week`() {
        fun card(date: LocalDate) = RecapSchedule.homeCardPeriod(RecapCadence.MONTHLY, date)

        assertThat(card(LocalDate.of(2026, 11, 1))).isEqualTo(month(2026, 10))
        assertThat(card(LocalDate.of(2026, 11, 7))).isEqualTo(month(2026, 10))
        assertThat(card(LocalDate.of(2026, 11, 8))).isNull()
        assertThat(card(LocalDate.of(2026, 11, 30))).isNull()
        // Across the turn of the year.
        assertThat(card(LocalDate.of(2027, 1, 3))).isEqualTo(month(2026, 12))
    }

    @Test
    fun `running year reads so far until december`() {
        assertThat(RecapSchedule.isSoFar(year(2026), LocalDate.of(2026, 10, 23))).isTrue()
        assertThat(RecapSchedule.isSoFar(year(2026), LocalDate.of(2026, 12, 2))).isFalse()
        assertThat(RecapSchedule.isSoFar(year(2025), LocalDate.of(2026, 10, 23))).isFalse()
    }

    @Test
    fun `running month reads so far through its last day`() {
        assertThat(RecapSchedule.isSoFar(month(2026, 10), LocalDate.of(2026, 10, 31))).isTrue()
        assertThat(RecapSchedule.isSoFar(month(2026, 10), LocalDate.of(2026, 11, 1))).isFalse()
        assertThat(RecapSchedule.isSoFar(month(2026, 11), LocalDate.of(2026, 10, 31))).isFalse()
    }

    @Test
    fun `stats entries put the year that just ended first until december`() {
        val totals = listOf(RecapPeriodTotal(year(2025), enough), RecapPeriodTotal(year(2026), enough))

        assertThat(RecapSchedule.statsEntries(RecapCadence.YEARLY, LocalDate.of(2026, 10, 23), totals)).containsExactly(
            RecapEntry(period = year(2025), isSoFar = false),
            RecapEntry(period = year(2026), isSoFar = true)
        ).inOrder()
        assertThat(RecapSchedule.statsEntries(RecapCadence.YEARLY, LocalDate.of(2026, 12, 5), totals)).containsExactly(
            RecapEntry(period = year(2026), isSoFar = false),
            RecapEntry(period = year(2025), isSoFar = false)
        ).inOrder()
    }

    @Test
    fun `stats entries put the month that just ended first until the sixteenth`() {
        val totals = listOf(RecapPeriodTotal(month(2026, 9), enough), RecapPeriodTotal(month(2026, 10), enough))

        assertThat(RecapSchedule.statsEntries(RecapCadence.MONTHLY, LocalDate.of(2026, 10, 15), totals)).containsExactly(
            RecapEntry(period = month(2026, 9), isSoFar = false),
            RecapEntry(period = month(2026, 10), isSoFar = true)
        ).inOrder()
        assertThat(RecapSchedule.statsEntries(RecapCadence.MONTHLY, LocalDate.of(2026, 10, 16), totals)).containsExactly(
            RecapEntry(period = month(2026, 10), isSoFar = true),
            RecapEntry(period = month(2026, 9), isSoFar = false)
        ).inOrder()
    }

    @Test
    fun `stats entries drop years with too little listening and years before the previous one`() {
        val totals = listOf(
            RecapPeriodTotal(year(2023), enough),
            RecapPeriodTotal(year(2024), enough),
            RecapPeriodTotal(year(2025), tooLittle),
            RecapPeriodTotal(year(2026), enough)
        )

        assertThat(RecapSchedule.statsEntries(RecapCadence.YEARLY, LocalDate.of(2026, 3, 1), totals)).containsExactly(
            RecapEntry(period = year(2026), isSoFar = true)
        )
        assertThat(RecapSchedule.statsEntries(RecapCadence.YEARLY, LocalDate.of(2026, 3, 1), emptyList())).isEmpty()
    }

    @Test
    fun `hub lists the featured recap first then every other one with enough listening newest first`() {
        val totals = listOf(
            RecapPeriodTotal(month(2026, 7), enough),
            RecapPeriodTotal(month(2026, 8), tooLittle),
            RecapPeriodTotal(month(2026, 9), enough),
            RecapPeriodTotal(month(2026, 10), enough),
            // Another cadence never mixes in.
            RecapPeriodTotal(year(2026), enough)
        )

        val entries = RecapSchedule.hubEntries(RecapCadence.MONTHLY, LocalDate.of(2026, 10, 3), totals)

        assertThat(entries).containsExactly(
            RecapEntry(period = month(2026, 9), isSoFar = false),
            RecapEntry(period = month(2026, 10), isSoFar = true),
            RecapEntry(period = month(2026, 7), isSoFar = false)
        ).inOrder()
    }

    @Test
    fun `hub without a featured recap still lists older ones newest first`() {
        val totals = listOf(RecapPeriodTotal(year(2022), enough), RecapPeriodTotal(year(2023), enough))

        assertThat(RecapSchedule.hubEntries(RecapCadence.YEARLY, LocalDate.of(2026, 3, 1), totals)).containsExactly(
            RecapEntry(period = year(2023), isSoFar = false),
            RecapEntry(period = year(2022), isSoFar = false)
        ).inOrder()
        assertThat(RecapSchedule.hubEntries(RecapCadence.YEARLY, LocalDate.of(2026, 3, 1), emptyList())).isEmpty()
    }

    @Test
    fun `enough listening means at least thirty minutes in that period`() {
        val totals = listOf(RecapPeriodTotal(year(2025), RecapSchedule.MIN_RECAP_LISTENING_MS))

        assertThat(RecapSchedule.hasEnoughListening(year(2025), totals)).isTrue()
        assertThat(RecapSchedule.hasEnoughListening(year(2026), totals)).isFalse()
    }
}
