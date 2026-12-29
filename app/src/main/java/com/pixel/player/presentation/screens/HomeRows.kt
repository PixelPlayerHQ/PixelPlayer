package com.pixel.player.presentation.screens

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.pixel.player.data.preferences.HomeSection
import com.pixel.player.presentation.library.KeepUnscrolledListAtTop
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList

/**
 * The sections that actually have rows, not just the ones enabled in settings. If a row loads
 * above the first one, keep the top visible until the user scrolls; after that follow the key.
 */
@Composable
internal fun rememberHomeRows(
    listState: LazyListState,
    arrangement: ImmutableList<HomeSection>,
    hasRecap: Boolean,
    hasContinueListening: Boolean,
    hasPins: Boolean,
    hasDailyMix: Boolean,
    hasJumpBackIn: Boolean,
    hasRecentlyPlayed: Boolean,
    hasRecentlyAdded: Boolean,
): ImmutableList<HomeSection> {
    val rows = remember(
        arrangement, hasRecap, hasContinueListening, hasPins, hasDailyMix, hasJumpBackIn,
        hasRecentlyPlayed, hasRecentlyAdded
    ) {
        arrangement.filter { section ->
            when (section) {
                HomeSection.YOUR_MIX, HomeSection.SMART_MIX, HomeSection.LISTENING_STATS -> true
                HomeSection.RECAP -> hasRecap
                HomeSection.CONTINUE_LISTENING -> hasContinueListening
                HomeSection.PINNED -> hasPins
                HomeSection.DAILY_MIX -> hasDailyMix
                HomeSection.JUMP_BACK_IN -> hasJumpBackIn
                HomeSection.RECENTLY_PLAYED -> hasRecentlyPlayed
                HomeSection.RECENTLY_ADDED -> hasRecentlyAdded
            }
        }.toImmutableList()
    }
    KeepUnscrolledListAtTop(listState, rows)
    return rows
}
