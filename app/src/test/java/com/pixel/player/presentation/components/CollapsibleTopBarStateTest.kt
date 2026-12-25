package com.pixel.player.presentation.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CollapsibleTopBarStateTest {

    private val listAtStart = LazyListState()
    private val scrolledList = LazyListState(firstVisibleItemIndex = 5, firstVisibleItemScrollOffset = 12)

    @Test
    fun `a bar opens over a list at its start and is collapsed over a restored position`() {
        assertThat(bar(listAtStart).heightPx).isEqualTo(300f)
        assertThat(bar(scrolledList).heightPx).isEqualTo(100f)
        assertThat(bar(LazyListState(firstVisibleItemScrollOffset = 1)).heightPx).isEqualTo(100f)
    }

    @Test
    fun `going back shows the bar as it was left`() {
        val collapsed = bar(listAtStart).apply { scroll(-500f) }
        assertThat(restored(collapsed, listAtStart).collapseFraction).isEqualTo(1f)

        val open = bar(listAtStart)
        assertThat(restored(open, listAtStart).collapseFraction).isEqualTo(0f)
    }

    @Test
    fun `a bar never comes back open over a scrolled list`() {
        assertThat(restored(bar(listAtStart), scrolledList).collapseFraction).isEqualTo(1f)
    }

    @Test
    fun `slow drags move the bar by fractions of a pixel`() {
        val bar = bar(listAtStart)

        repeat(10) { assertThat(bar.scroll(-0.3f)).isEqualTo(-0.3f) }

        assertThat(bar.heightPx).isWithin(0.01f).of(297f)
    }

    @Test
    fun `the list gets exactly what the bar leaves of a scroll`() {
        val bar = bar(listAtStart)

        assertThat(bar.scroll(-150f)).isEqualTo(-150f)
        assertThat(bar.scroll(-150f)).isWithin(0.01f).of(-50f)
        assertThat(bar.scroll(-150f)).isEqualTo(0f)
        assertThat(bar.heightPx).isEqualTo(100f)
    }

    @Test
    fun `the bar stays collapsed until the list is back at its start`() {
        val bar = bar(scrolledList)

        assertThat(bar.scroll(80f)).isEqualTo(0f)
        assertThat(bar.collapseFraction).isEqualTo(1f)
    }

    private fun bar(list: LazyListState) =
        CollapsibleTopBarState(list).apply { updateHeights(100.dp, 300.dp, Density(1f)) }

    private fun CollapsibleTopBarState.scroll(deltaPx: Float): Float =
        nestedScrollConnection.onPreScroll(Offset(0f, deltaPx), NestedScrollSource.UserInput).y

    /** What the page shows after [bar] was saved and [list] was restored. */
    private fun restored(bar: CollapsibleTopBarState, list: LazyListState): CollapsibleTopBarState {
        val saved = with(CollapsibleTopBarState.saver(bar.lazyListState, opensWhenPulled = false)) {
            SaverScope { true }.save(bar)
        }
        return CollapsibleTopBarState.saver(list, opensWhenPulled = false).restore(saved!!)!!
    }
}
