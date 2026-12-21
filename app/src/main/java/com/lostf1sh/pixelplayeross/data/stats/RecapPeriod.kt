package com.lostf1sh.pixelplayeross.data.stats

import java.time.LocalDate
import java.time.YearMonth

/** How often recaps come: one per calendar year (the default) or one per calendar month. */
enum class RecapCadence { YEARLY, MONTHLY }

/**
 * The calendar window a recap tells. Ids are stable strings (`y2026`, `m2026-11`), so a period
 * travels through a navigation route and survives process death.
 */
sealed interface RecapPeriod {
    val id: String
    val year: Int
    val cadence: RecapCadence

    /** The first day of the period. */
    val firstDay: LocalDate

    /** The first day after the period. */
    val nextFirstDay: LocalDate

    /** The period of the same cadence just before this one. */
    val previous: RecapPeriod

    fun contains(date: LocalDate): Boolean = !date.isBefore(firstDay) && date.isBefore(nextFirstDay)

    data class Year(override val year: Int) : RecapPeriod {
        override val id: String get() = "y$year"
        override val cadence: RecapCadence get() = RecapCadence.YEARLY
        override val firstDay: LocalDate get() = LocalDate.of(year, 1, 1)
        override val nextFirstDay: LocalDate get() = firstDay.plusYears(1)
        override val previous: RecapPeriod get() = Year(year - 1)
    }

    data class Month(override val year: Int, val month: Int) : RecapPeriod {
        init {
            require(month in 1..12) { "Month out of range: $month" }
        }

        val yearMonth: YearMonth get() = YearMonth.of(year, month)
        override val id: String get() = "m$year-${month.toString().padStart(2, '0')}"
        override val cadence: RecapCadence get() = RecapCadence.MONTHLY
        override val firstDay: LocalDate get() = yearMonth.atDay(1)
        override val nextFirstDay: LocalDate get() = firstDay.plusMonths(1)
        override val previous: RecapPeriod get() = yearMonth.minusMonths(1).let { Month(it.year, it.monthValue) }
    }

    companion object {
        /** The period with [id], or null for anything that is not a well-formed period id. */
        fun parse(id: String?): RecapPeriod? {
            if (id.isNullOrEmpty()) return null
            val body = id.substring(1)
            return when (id[0]) {
                'y' -> body.toIntOrNull()?.takeIf { it in RecapYearRange }?.let(::Year)
                'm' -> {
                    val parts = body.split('-')
                    val year = parts.getOrNull(0)?.toIntOrNull()?.takeIf { it in RecapYearRange }
                    val month = parts.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 }
                    if (parts.size == 2 && year != null && month != null) Month(year, month) else null
                }
                else -> null
            }
        }

        /** The period of [cadence] that [date] falls in. */
        fun containing(date: LocalDate, cadence: RecapCadence): RecapPeriod = when (cadence) {
            RecapCadence.YEARLY -> Year(date.year)
            RecapCadence.MONTHLY -> Month(date.year, date.monthValue)
        }
    }
}

/** Total listened time in one recap period. */
data class RecapPeriodTotal(
    val period: RecapPeriod,
    val listenedMs: Long
)
