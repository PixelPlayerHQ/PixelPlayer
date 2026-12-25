package com.pixel.player.utils

import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow

/** How often a collected day looks again, in case the clock or time zone was changed. */
private val DAY_CHECK_INTERVAL_MS: Long = TimeUnit.MINUTES.toMillis(1)

/**
 * Today, with the time zone it is today in: the same date starts and ends at other moments in
 * another zone, so anything grouped by day depends on both.
 */
internal data class CurrentDay(val date: LocalDate, val zone: ZoneId)

/**
 * The current day, emitted again whenever it changes while collected: at midnight, and within
 * [DAY_CHECK_INTERVAL_MS] of the clock or time zone being changed. Without it a screen left open
 * across midnight would keep showing yesterday as today. [clock] is asked every time, so by
 * default the day follows the system's current zone.
 */
internal fun currentDayFlow(clock: () -> Clock = Clock::systemDefaultZone): Flow<CurrentDay> = flow {
    while (true) {
        val now = ZonedDateTime.now(clock())
        emit(CurrentDay(now.toLocalDate(), now.zone))
        val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        delay(Duration.between(now, nextMidnight).toMillis().coerceIn(1L, DAY_CHECK_INTERVAL_MS))
    }
}.distinctUntilChanged()
