package com.lostf1sh.pixelplayeross.data.abloop

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AbLoopTest {

    @Test
    fun `B needs an A on the same song and some distance`() {
        assertThat(AbLoop.markB(null, "s", 5_000, 60_000)).isNull()
        val a = AbLoop.markA(null, "s", 10_000)
        assertThat(AbLoop.markB(a, "other", 20_000, 60_000)).isNull()
        assertThat(AbLoop.markB(a, "s", 10_200, 60_000)).isNull()
        assertThat(AbLoop.markB(a, "s", 20_000, 60_000)).isEqualTo(AbLoopMarkers("s", 10_000, 20_000))
    }

    @Test
    fun `B stays clear of the song end`() {
        val a = AbLoop.markA(null, "s", 10_000)
        assertThat(AbLoop.markB(a, "s", 60_000, 60_000)!!.endMs).isEqualTo(60_000 - AbLoop.END_GUARD_MS)
    }

    @Test
    fun `moving A past B drops B`() {
        val loop = AbLoopMarkers("s", 10_000, 20_000)
        assertThat(AbLoop.markA(loop, "s", 5_000)).isEqualTo(AbLoopMarkers("s", 5_000, 20_000))
        assertThat(AbLoop.markA(loop, "s", 25_000)).isEqualTo(AbLoopMarkers("s", 25_000, null))
    }

    @Test
    fun `long-press cycles A then B then off`() {
        val a = AbLoop.cycle(null, "s", 1_000, 60_000)
        assertThat(a).isEqualTo(AbLoopMarkers("s", 1_000, null))
        val ab = AbLoop.cycle(a, "s", 9_000, 60_000)
        assertThat(ab).isEqualTo(AbLoopMarkers("s", 1_000, 9_000))
        assertThat(AbLoop.cycle(ab, "s", 12_000, 60_000)).isNull()
        // B too close to A re-marks A instead of failing silently.
        assertThat(AbLoop.cycle(a, "s", 1_100, 60_000)).isEqualTo(AbLoopMarkers("s", 1_100, null))
    }

    @Test
    fun `checks are scheduled for when B is reached at the current speed`() {
        val loop = AbLoopMarkers("s", 1_000, 9_000)
        assertThat(AbLoop.decide(loop, 5_000, 2f, passedB = false)).isEqualTo(AbLoopAction.CheckAfter(2_000))
        assertThat(AbLoop.decide(loop, 8_990, 1f, passedB = false)).isEqualTo(AbLoopAction.SeekTo(1_000))
        // A check that fires late still loops.
        assertThat(AbLoop.decide(loop, 9_400, 1f, passedB = false)).isEqualTo(AbLoopAction.SeekTo(1_000))
        // After the user sought beyond B, playback continues.
        assertThat(AbLoop.decide(loop, 9_400, 1f, passedB = true)).isEqualTo(AbLoopAction.Idle)
        assertThat(AbLoop.decide(AbLoopMarkers("s", 1_000), 5_000, 1f, passedB = false)).isEqualTo(AbLoopAction.Idle)
    }
}
