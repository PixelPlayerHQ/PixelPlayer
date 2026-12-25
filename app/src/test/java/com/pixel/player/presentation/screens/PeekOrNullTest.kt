package com.pixel.player.presentation.screens

import androidx.paging.compose.LazyPagingItems
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test

class PeekOrNullTest {

    @Test
    fun `an index the list no longer has gives null`() {
        val left = listOf("a", "b")
        val items = mockk<LazyPagingItems<String>> {
            every { itemCount } returns left.size
            every { peek(any()) } answers { left[firstArg()] }
        }

        assertThat(items.peekOrNull(1)).isEqualTo("b")
        assertThat(items.peekOrNull(2)).isNull()
        assertThat(items.peekOrNull(-1)).isNull()
    }
}
