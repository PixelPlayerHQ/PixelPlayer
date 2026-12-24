package com.pixel.player.presentation.viewmodel

import android.content.IntentSender
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SystemConsentPromptTest {

    private val asked = mutableListOf<List<Int>>()

    private suspend fun ask(fileCount: Int, vararg answers: Boolean?, onGranted: (List<Int>) -> Unit = {}) =
        askForAccess((1..fileCount).toList(), maxPerRequest = 10, onGranted = { onGranted(it) }) { group ->
            asked += group
            answers[asked.lastIndex]
        }

    @Test
    fun `a group the system can't ask about does not stop the others`() = runTest {
        val access = ask(25, true, null, true)

        assertThat(access.granted).containsExactlyElementsIn((1..10) + (21..25)).inOrder()
        assertThat(access.unavailable).containsExactlyElementsIn(11..20).inOrder()
        assertThat(access.refused).isEmpty()
    }

    @Test
    fun `asking goes on after a dialog that can't be made and one nobody waits for any more`() = runTest {
        val prompt = SystemConsentPrompt()
        assertThat(prompt.ask { null }).isNull()

        val abandoned = async { prompt.ask { mockk<IntentSender>() } }
        runCurrent()
        abandoned.cancelAndJoin()
        assertThat(prompt.request.value).isNull()

        val answer = async { prompt.ask { mockk<IntentSender>() } }
        runCurrent()
        prompt.onAnswered(true)
        assertThat(answer.await()).isTrue()
    }
}
