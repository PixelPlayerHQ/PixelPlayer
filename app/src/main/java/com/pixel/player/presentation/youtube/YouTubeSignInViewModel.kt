package com.pixel.player.presentation.youtube

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.R
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeChannel
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.YouTubeWebSession
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** What the sign-in screen shows. */
@Immutable
sealed interface YouTubeSignInStep {
    /** What signing in brings. */
    data object Intro : YouTubeSignInStep

    /** Google's own page. */
    data object Page : YouTubeSignInStep

    data object Waiting : YouTubeSignInStep
    data class ChooseChannel(val channels: ImmutableList<YouTubeChannel>) : YouTubeSignInStep
    data class Failed(val failure: YouTubeSignInFailure) : YouTubeSignInStep
    data class Done(val name: String) : YouTubeSignInStep

    /** The beta was turned off elsewhere, and with it ends the sign-in. */
    data object TurnedOff : YouTubeSignInStep
}

/** [needsPage] when only signing in again on Google's page helps. */
enum class YouTubeSignInFailure(
    @get:StringRes val titleRes: Int,
    @get:StringRes val messageRes: Int,
    val needsPage: Boolean,
) {
    NO_WEB_VIEW(R.string.youtube_sign_in_no_web_view_title, R.string.youtube_sign_in_no_web_view_message, true),

    /** The page broke, or never said who signed in. */
    UNFINISHED(R.string.youtube_sign_in_unfinished_title, R.string.youtube_sign_in_unfinished_message, true),
    REFUSED(R.string.youtube_sign_in_refused_title, R.string.youtube_sign_in_refused_message, true),

    /** It is not kept at all rather than without encryption. */
    NOT_SAVED(R.string.youtube_sign_in_not_saved_title, R.string.youtube_sign_in_not_saved_message, false),
    OFFLINE(R.string.youtube_problem_offline_title, R.string.youtube_sign_in_offline_message, false),
    BLOCKED(R.string.youtube_problem_blocked_title, R.string.youtube_problem_blocked_message, false),
    CHANGED(R.string.youtube_problem_changed_title, R.string.youtube_problem_changed_message, false),
}

@HiltViewModel
class YouTubeSignInViewModel @Inject constructor(
    private val accounts: Lazy<YouTubeAccounts>,
    private val preferences: YouTubeMusicPreferences,
    internal val traces: YouTubeSignInTraces,
) : ViewModel() {

    private val _step = MutableStateFlow<YouTubeSignInStep>(YouTubeSignInStep.Intro)
    val step: StateFlow<YouTubeSignInStep> = _step.asStateFlow()

    private var session: YouTubeWebSession? = null
    private var channel: YouTubeChannel? = null
    private var request: Job? = null

    init {
        viewModelScope.launch {
            preferences.enabled.filter { isOn -> !isOn }.collect {
                if (_step.value !is YouTubeSignInStep.Done) {
                    forget()
                    _step.value = YouTubeSignInStep.TurnedOff
                }
            }
        }
    }

    fun openPage() {
        forget()
        request = viewModelScope.launch {
            if (preferences.enabled.first()) _step.value = YouTubeSignInStep.Page
        }
    }

    fun onPageFailed(failure: YouTubeSignInFailure) {
        if (_step.value == YouTubeSignInStep.Page) _step.value = YouTubeSignInStep.Failed(failure)
    }

    fun onSession(session: YouTubeWebSession) {
        if (_step.value != YouTubeSignInStep.Page) return
        this.session = session
        findChannels(session)
    }

    fun choose(channel: YouTubeChannel) {
        signIn(session ?: return, channel)
    }

    fun retry() {
        val failure = (_step.value as? YouTubeSignInStep.Failed)?.failure ?: return
        val session = session
        val channel = channel
        when {
            failure.needsPage || session == null -> openPage()
            channel != null -> signIn(session, channel)
            else -> findChannels(session)
        }
    }

    /** Back to the start, without anything that was signed in on the way. */
    fun cancel() {
        forget()
        _step.value = YouTubeSignInStep.Intro
    }

    private fun findChannels(session: YouTubeWebSession) = ask {
        val channels = accounts.get().channelsOf(session)
        when (channels.size) {
            0 -> YouTubeSignInStep.Failed(YouTubeSignInFailure.REFUSED)
            1 -> keep(session, channels.single())
            else -> YouTubeSignInStep.ChooseChannel(channels.toImmutableList())
        }
    }

    private fun signIn(session: YouTubeWebSession, channel: YouTubeChannel) = ask { keep(session, channel) }

    private suspend fun keep(session: YouTubeWebSession, channel: YouTubeChannel): YouTubeSignInStep {
        this.channel = channel
        accounts.get().signIn(session, channel)
        this.session = null
        return YouTubeSignInStep.Done(channel.name)
    }

    private fun ask(block: suspend () -> YouTubeSignInStep) {
        request?.cancel()
        _step.value = YouTubeSignInStep.Waiting
        request = viewModelScope.launch {
            _step.value = when (val answer = loadFromYouTube { preferences.whileEnabled(block) }) {
                is YouTubeLoad.Ready -> answer.value
                is YouTubeLoad.Failed -> YouTubeSignInStep.Failed(failureOf(answer.problem))
                YouTubeLoad.Loading -> YouTubeSignInStep.Waiting
            }
        }
    }

    private fun failureOf(problem: YouTubeProblem) = when (problem) {
        YouTubeProblem.OFFLINE -> YouTubeSignInFailure.OFFLINE
        YouTubeProblem.BLOCKED -> YouTubeSignInFailure.BLOCKED
        YouTubeProblem.CHANGED -> YouTubeSignInFailure.CHANGED
        YouTubeProblem.SIGNED_OUT -> YouTubeSignInFailure.REFUSED
        YouTubeProblem.UNAVAILABLE -> YouTubeSignInFailure.NOT_SAVED
    }

    private fun forget() {
        request?.cancel()
        session = null
        channel = null
    }
}
