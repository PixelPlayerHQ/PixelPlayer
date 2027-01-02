package com.pixel.player.presentation.youtube

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeChannel
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.YouTubeWebSession
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeSignInViewModelTest {

    private val accounts = mockk<YouTubeAccounts>()
    private val isOn = MutableStateFlow(true)
    private val preferences = mockk<YouTubeMusicPreferences> { every { enabled } returns isOn }
    private val session = YouTubeWebSession("SAPISID=a", "visitor", "user||", "0")

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        coEvery { accounts.channelsOf(session) } returns listOf(OWN)
        coEvery { accounts.signIn(session, any()) } returns Unit
    }

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `the only channel is signed in without a question`() {
        val viewModel = viewModelAtPage()

        viewModel.onSession(session)

        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.Done("Ana"))
        coVerify(exactly = 1) { accounts.signIn(session, OWN) }
    }

    @Test
    fun `of several channels the chosen one is signed in`() {
        coEvery { accounts.channelsOf(session) } returns listOf(OWN, BAND)
        val viewModel = viewModelAtPage()

        viewModel.onSession(session)
        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.ChooseChannel(persistentListOf(OWN, BAND)))
        coVerify(exactly = 0) { accounts.signIn(any(), any()) }

        viewModel.choose(BAND)
        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.Done("The Band"))
        coVerify(exactly = 1) { accounts.signIn(session, BAND) }
    }

    @Test
    fun `after a lost connection the same channel is tried again`() {
        coEvery { accounts.channelsOf(session) } returns listOf(OWN, BAND)
        coEvery { accounts.signIn(session, BAND) } throws YouTubeException(YouTubeProblem.OFFLINE, "offline") andThen Unit
        val viewModel = viewModelAtPage()
        viewModel.onSession(session)

        viewModel.choose(BAND)
        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.Failed(YouTubeSignInFailure.OFFLINE))

        viewModel.retry()
        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.Done("The Band"))
        coVerify(exactly = 1) { accounts.channelsOf(session) }
    }

    @Test
    fun `a sign-in YouTube refuses starts over on Google's page`() {
        coEvery { accounts.channelsOf(session) } throws YouTubeException(YouTubeProblem.SIGNED_OUT, "refused")
        val viewModel = viewModelAtPage()

        viewModel.onSession(session)
        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.Failed(YouTubeSignInFailure.REFUSED))

        viewModel.retry()
        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.Page)
    }

    @Test
    fun `an answer after leaving signs nobody in`() {
        val channels = CompletableDeferred<List<YouTubeChannel>>()
        coEvery { accounts.channelsOf(session) } coAnswers { channels.await() }
        val viewModel = viewModelAtPage()
        viewModel.onSession(session)
        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.Waiting)

        viewModel.cancel()
        channels.complete(listOf(OWN))

        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.Intro)
        coVerify(exactly = 0) { accounts.signIn(any(), any()) }
    }

    @Test
    fun `a page that was left reports nothing any more`() {
        val viewModel = viewModelAtPage()
        viewModel.cancel()

        viewModel.onSession(session)
        viewModel.onPageFailed(YouTubeSignInFailure.UNFINISHED)

        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.Intro)
        coVerify(exactly = 0) { accounts.channelsOf(any()) }
    }

    @Test
    fun `Google's page stays closed while the beta is off`() {
        isOn.value = false

        assertThat(viewModelAtPage().step.value).isEqualTo(YouTubeSignInStep.TurnedOff)
    }

    @Test
    fun `turning the beta off closes Google's page`() {
        val viewModel = viewModelAtPage()
        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.Page)

        isOn.value = false
        viewModel.onSession(session)

        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.TurnedOff)
        coVerify(exactly = 0) { accounts.channelsOf(any()) }
    }

    @Test
    fun `turning the beta off while YouTube is asked signs nobody in`() {
        val channels = CompletableDeferred<List<YouTubeChannel>>()
        coEvery { accounts.channelsOf(session) } coAnswers { channels.await() }
        val viewModel = viewModelAtPage()
        viewModel.onSession(session)

        isOn.value = false
        channels.complete(listOf(OWN))

        assertThat(viewModel.step.value).isEqualTo(YouTubeSignInStep.TurnedOff)
        coVerify(exactly = 0) { accounts.signIn(any(), any()) }
    }

    private fun viewModelAtPage() = YouTubeSignInViewModel({ accounts }, preferences, mockk()).apply { openPage() }

    private companion object {
        val OWN = YouTubeChannel(pageId = null, name = "Ana", isSelected = true)
        val BAND = YouTubeChannel(pageId = "1", name = "The Band")
    }
}
