package com.pixel.player.presentation.radio

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.radio.RadioBrowserClient
import com.pixel.player.data.radio.RadioLibraryStore
import com.pixel.player.data.radio.RadioRepository
import com.pixel.player.data.radio.RadioStation
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.utils.AppLocaleManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class RadioViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainCoroutineExtension = MainCoroutineExtension(testDispatcher)

    private val dispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private class MemoryStore : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(data.value).also { data.value = it }
    }

    private val library = RadioLibraryStore(MemoryStore())

    private val searches = mutableListOf<String>()
    private val countryRequests = mutableListOf<String>()

    /** Answers a search for a station name; by default with one station of that name. */
    private var answerSearch: suspend (String) -> String = { stationNamed(it) }

    private val client = mockk<RadioBrowserClient> {
        coEvery { get(any<String>(), any()) } coAnswers {
            val query = secondArg<Map<String, String>>()
            query["countrycode"]?.let { countryRequests += it }
            query["name"]?.let { name ->
                searches += name
                answerSearch(name)
            } ?: "[]"
        }
    }

    @BeforeEach
    fun setUp() {
        mockkObject(AppLocaleManager)
        every { AppLocaleManager.deviceRegion(any()) } returns "DE"
    }

    @AfterEach
    fun tearDown() = unmockkObject(AppLocaleManager)

    @Test
    fun `a picked country is back on the next visit without asking for the device region first`() = runTest {
        viewModel().selectCountry("TR")
        advanceUntilIdle()

        val nextVisit = viewModel()
        collect(nextVisit.countryCode)
        collect(nextVisit.countryStations)
        advanceUntilIdle()

        assertThat(nextVisit.countryCode.value).isEqualTo("TR")
        assertThat(countryRequests).containsExactly("TR")
    }

    @Test
    fun `retry loads the failed section and leaves the loaded ones alone`() = runTest {
        val station = RadioStation(uuid = "u", name = "Jazz FM", streamUrl = "https://s")
        var isOnline = true
        // Without the repository's cache, as after its lists have expired.
        val repository = mockk<RadioRepository> {
            every { favorites } returns flowOf(emptyList())
            every { recents } returns flowOf(emptyList())
            every { countryCode } returns flowOf("DE")
            coEvery { topStations(any()) } answers { if (isOnline) listOf(station) else throw IOException("offline") }
            coEvery { stationsWithTag(any(), any()) } answers {
                if (isOnline) listOf(station) else throw IOException("offline")
            }
        }
        val viewModel = RadioViewModel(repository, SavedStateHandle())
        collect(viewModel.topStations)
        collect(viewModel.tagStations)
        advanceUntilIdle()

        isOnline = false
        viewModel.selectTag("jazz")
        advanceUntilIdle()
        viewModel.retry()
        advanceUntilIdle()
        assertThat(viewModel.topStations.value.names()).containsExactly("Jazz FM")
        assertThat(viewModel.tagStations.value).isEqualTo(RadioLoad.Failed)

        isOnline = true
        viewModel.retry()
        advanceUntilIdle()
        assertThat(viewModel.tagStations.value.names()).containsExactly("Jazz FM")
        coVerify(exactly = 1) { repository.topStations(any()) }
    }

    @Test
    fun `found stations stay until the next search answers`() = runTest {
        val viewModel = viewModel()
        collect(viewModel.searchResults)
        viewModel.onQueryChange("jazz")
        advanceUntilIdle()

        val answer = CompletableDeferred<String>()
        answerSearch = { answer.await() }
        viewModel.onQueryChange("jazz f")
        advanceUntilIdle()
        viewModel.onQueryChange("jazz fm")
        advanceUntilIdle()
        assertThat(searches).containsExactly("jazz", "jazz f", "jazz fm").inOrder()
        assertThat(viewModel.searchResults.value.names()).containsExactly("jazz")

        answer.completeExceptionally(IOException("offline"))
        advanceUntilIdle()
        assertThat(viewModel.searchResults.value).isEqualTo(RadioLoad.Failed)

        answerSearch = { CompletableDeferred<String>().await() }
        viewModel.retry()
        advanceUntilIdle()
        assertThat(viewModel.searchResults.value).isEqualTo(RadioLoad.Loading)
    }

    /** A screen opened anew; only what the library keeps carries over. */
    private fun viewModel() = RadioViewModel(
        repository = RadioRepository(
            client = client,
            library = library,
            appScope = CoroutineScope(testDispatcher),
            dispatchers = dispatchers,
            context = mockk(),
        ),
        savedStateHandle = SavedStateHandle(),
    )

    private fun TestScope.collect(flow: Flow<*>) {
        backgroundScope.launch { flow.collect {} }
        runCurrent()
    }

    private fun RadioLoad<List<RadioStation>>.names(): List<String> =
        (this as RadioLoad.Ready).value.map { it.name }

    private fun stationNamed(name: String): String =
        """[{"stationuuid": "id-$name", "name": "$name", "url": "https://stream.example.org/$name"}]"""
}
