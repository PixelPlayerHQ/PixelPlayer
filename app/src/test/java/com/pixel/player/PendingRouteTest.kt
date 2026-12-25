package com.pixel.player

import android.os.Bundle
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test

class PendingRouteTest {

    @Test
    fun `a route survives the activity being recreated until it was opened`() {
        val pending = PendingRoute()
        pending.request("updates")
        assertThat(recreated(pending).route.value).isEqualTo("updates")

        pending.clear("updates")
        assertThat(recreated(pending).route.value).isNull()
    }

    @Test
    fun `opening a route keeps the one requested meanwhile`() {
        val pending = PendingRoute()
        pending.request("playlist_detail/7")
        pending.request("updates")
        pending.clear("playlist_detail/7")

        assertThat(pending.route.value).isEqualTo("updates")
    }

    private fun recreated(pending: PendingRoute): PendingRoute {
        val saved = mutableMapOf<String, String?>()
        val state = mockk<Bundle> {
            every { putString(any(), any()) } answers { saved[firstArg()] = secondArg() }
            every { getString(any()) } answers { saved[firstArg()] }
        }
        pending.saveTo(state)
        return PendingRoute().apply { restoreFrom(state) }
    }
}
