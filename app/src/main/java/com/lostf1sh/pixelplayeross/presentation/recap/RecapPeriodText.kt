package com.lostf1sh.pixelplayeross.presentation.recap

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalResources
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.stats.RecapPeriod
import java.time.format.DateTimeFormatter
import java.util.Locale

// How recap texts name their period. Yearly strings take the year as a number (%1$d) and keep
// their existing translations; monthly ones are separate strings taking the month as text (%1$s).

private val Resources.locale: Locale get() = configuration.locales[0]

private val RecapMonthYearFormatters =
    java.util.concurrent.ConcurrentHashMap<Locale, DateTimeFormatter>()
private val RecapMonthOnlyFormatters =
    java.util.concurrent.ConcurrentHashMap<Locale, DateTimeFormatter>()

/** "2026" for a year, "November 2026" (in the locale's own order) for a month. */
internal fun recapPeriodLabel(period: RecapPeriod, locale: Locale): String = when (period) {
    is RecapPeriod.Year -> String.format(locale, "%d", period.year)
    is RecapPeriod.Month -> RecapMonthYearFormatters.computeIfAbsent(locale) {
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(it, "LLLLyyyy"), it)
    }.format(period.yearMonth)
}

/** The big word on the intro slide: the year, or the month's name. */
internal fun recapPeriodHeadline(period: RecapPeriod, locale: Locale): String = when (period) {
    is RecapPeriod.Year -> String.format(locale, "%d", period.year)
    is RecapPeriod.Month -> RecapMonthOnlyFormatters.computeIfAbsent(locale) {
        DateTimeFormatter.ofPattern("LLLL", it)
    }.format(period.yearMonth)
}

/** [yearRes] formatted with the year, or [monthRes] formatted with the month's label. */
internal fun Resources.recapPeriodString(period: RecapPeriod, @StringRes yearRes: Int, @StringRes monthRes: Int): String =
    when (period) {
        is RecapPeriod.Year -> getString(yearRes, period.year)
        is RecapPeriod.Month -> getString(monthRes, recapPeriodLabel(period, locale))
    }

@Composable
@ReadOnlyComposable
internal fun recapPeriodString(period: RecapPeriod, @StringRes yearRes: Int, @StringRes monthRes: Int): String =
    LocalResources.current.recapPeriodString(period, yearRes, monthRes)

/** [yearRes] for a yearly recap, [monthRes] for a monthly one; neither takes arguments. */
@StringRes
internal fun RecapPeriod.pick(@StringRes yearRes: Int, @StringRes monthRes: Int): Int = when (this) {
    is RecapPeriod.Year -> yearRes
    is RecapPeriod.Month -> monthRes
}

/** Name of [period]'s recap mix, as a queue and as a saved playlist. */
internal fun recapMixName(resources: Resources, period: RecapPeriod): String =
    resources.getString(R.string.recap_mix_name, recapPeriodLabel(period, resources.locale))

/** Title of the card that opens [entry]: "Your 2026 Recap", "Your November 2026 so far". */
internal fun recapEntryTitle(resources: Resources, entry: RecapEntry): String =
    if (entry.isSoFar) {
        resources.recapPeriodString(entry.period, R.string.recap_card_title_so_far, R.string.recap_card_title_so_far_month)
    } else {
        resources.recapPeriodString(entry.period, R.string.recap_card_title, R.string.recap_card_title_month)
    }
