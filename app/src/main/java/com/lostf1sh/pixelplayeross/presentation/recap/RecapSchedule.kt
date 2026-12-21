package com.lostf1sh.pixelplayeross.presentation.recap

import androidx.compose.runtime.Immutable
import com.lostf1sh.pixelplayeross.data.stats.RecapCadence
import com.lostf1sh.pixelplayeross.data.stats.RecapPeriod
import com.lostf1sh.pixelplayeross.data.stats.RecapPeriodTotal
import java.time.LocalDate
import java.time.Month
import java.util.concurrent.TimeUnit

/** A recap the app offers to open. */
@Immutable
data class RecapEntry(
    val period: RecapPeriod,
    /** True for a recap of a period still running, which reads "so far". */
    val isSoFar: Boolean
)

/** When recaps are offered, and for which periods. Pure, so it is driven by explicit dates. */
internal object RecapSchedule {

    /** Less listening than this makes too thin a story to offer. */
    val MIN_RECAP_LISTENING_MS: Long = TimeUnit.MINUTES.toMillis(30)

    /** The yearly Home card stays up to and including this day of January. */
    private const val HOME_CARD_LAST_JANUARY_DAY = 15

    /** The monthly Home card stays up to and including this day of the next month. */
    private const val HOME_CARD_LAST_MONTH_DAY = 7

    /** From this day of a month on, the running month leads the Stats entries. */
    private const val MONTH_LEADS_FROM_DAY = 16

    /**
     * The period the Home card offers on [today]. Yearly: the running year through December,
     * then the year that just ended for the first half of January. Monthly: the month that just
     * ended, for the first week of the new one. Null the rest of the time.
     */
    fun homeCardPeriod(cadence: RecapCadence, today: LocalDate): RecapPeriod? = when (cadence) {
        RecapCadence.YEARLY -> when {
            today.month == Month.DECEMBER -> RecapPeriod.Year(today.year)
            today.month == Month.JANUARY && today.dayOfMonth <= HOME_CARD_LAST_JANUARY_DAY ->
                RecapPeriod.Year(today.year - 1)
            else -> null
        }
        RecapCadence.MONTHLY ->
            RecapPeriod.containing(today, cadence).previous.takeIf { today.dayOfMonth <= HOME_CARD_LAST_MONTH_DAY }
    }

    /**
     * Whether a recap of [period] made on [today] only covers part of it. December already
     * counts as the whole year, so the seasonal yearly recap is not labelled "so far".
     */
    fun isSoFar(period: RecapPeriod, today: LocalDate): Boolean = when (period) {
        is RecapPeriod.Year -> period.year == today.year && today.month != Month.DECEMBER
        is RecapPeriod.Month -> period.contains(today)
    }

    /** Whether [period] has enough listening in [totals] for a recap. */
    fun hasEnoughListening(period: RecapPeriod, totals: List<RecapPeriodTotal>): Boolean =
        (totals.firstOrNull { it.period == period }?.listenedMs ?: 0L) >= MIN_RECAP_LISTENING_MS

    /**
     * Recaps the Stats screen offers on [today], most relevant first: the running and the
     * previous period only (yearly history is kept for two years, so older years are partial).
     * The period that just ended leads until the running one has most of its story: from
     * December for a year, from the second half for a month.
     */
    fun statsEntries(cadence: RecapCadence, today: LocalDate, totals: List<RecapPeriodTotal>): List<RecapEntry> {
        val current = RecapPeriod.containing(today, cadence)
        val currentLeads = when (cadence) {
            RecapCadence.YEARLY -> today.month == Month.DECEMBER
            RecapCadence.MONTHLY -> today.dayOfMonth >= MONTH_LEADS_FROM_DAY
        }
        val order = if (currentLeads) listOf(current, current.previous) else listOf(current.previous, current)
        return order
            .filter { hasEnoughListening(it, totals) }
            .map { RecapEntry(period = it, isSoFar = isSoFar(it, today)) }
    }

    /**
     * Every recap of [cadence] in [totals] with enough listening, for the recap hub: the one the
     * Stats screen leads with first, then the rest newest first.
     */
    fun hubEntries(cadence: RecapCadence, today: LocalDate, totals: List<RecapPeriodTotal>): List<RecapEntry> {
        val featured = statsEntries(cadence, today, totals).firstOrNull()
        val rest = totals
            .filter { it.period.cadence == cadence && it.period != featured?.period && !it.period.firstDay.isAfter(today) }
            .filter { it.listenedMs >= MIN_RECAP_LISTENING_MS }
            .sortedByDescending { it.period.firstDay }
            .map { RecapEntry(period = it.period, isSoFar = isSoFar(it.period, today)) }
        return listOfNotNull(featured) + rest
    }
}
