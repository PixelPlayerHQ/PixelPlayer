package com.pixel.player.presentation.viewmodel

import android.content.IntentSender
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shows the system dialogs that ask for access to files, one at a time, and hands each answer to
 * the coroutine that asked. A request waits in [request] until the UI takes it, so one made while
 * the app is in the background is shown when it comes back.
 */
internal class SystemConsentPrompt {
    private val oneAtATime = Mutex()
    private val _request = MutableStateFlow<IntentSender?>(null)

    /** The dialog to show now; the UI reports [onShown] and then [onAnswered]. */
    val request: StateFlow<IntentSender?> = _request.asStateFlow()

    private var answer: CompletableDeferred<Boolean>? = null

    /**
     * Whether the user agreed to the dialog [create] returns, or null when it returns none. It runs
     * once every earlier dialog is answered: a new system request cancels the one made before it.
     */
    suspend fun ask(create: suspend () -> IntentSender?): Boolean? = oneAtATime.withLock {
        val intentSender = create() ?: return null
        val answer = CompletableDeferred<Boolean>().also { this.answer = it }
        _request.value = intentSender
        try {
            answer.await()
        } finally {
            _request.value = null
            this.answer = null
        }
    }

    fun onShown() {
        _request.value = null
    }

    fun onAnswered(granted: Boolean) {
        answer?.complete(granted)
    }
}

/**
 * What came of asking for access to many files: the user [granted] or [refused] it, or there was
 * no way to ask ([unavailable]).
 */
internal class FileAccess<T>(val granted: List<T>, val refused: List<T>, val unavailable: List<T>)

/**
 * Asks for access to [files], at most [maxPerRequest] per dialog. [ask] returns the answer for a
 * group, or null when no dialog can be made for it. [onGranted] runs after each agreement, before
 * the next dialog. The first refusal ends it: everything not granted by then counts as refused.
 */
internal suspend fun <T> askForAccess(
    files: List<T>,
    maxPerRequest: Int,
    onGranted: suspend (List<T>) -> Unit = {},
    ask: suspend (List<T>) -> Boolean?
): FileAccess<T> {
    val granted = ArrayList<T>(files.size)
    val unavailable = ArrayList<T>()
    val groups = files.chunked(maxPerRequest)
    groups.forEachIndexed { index, group ->
        when (ask(group)) {
            true -> {
                granted += group
                onGranted(group)
            }
            false -> return FileAccess(granted, refused = groups.drop(index).flatten(), unavailable)
            null -> unavailable += group
        }
    }
    return FileAccess(granted, refused = emptyList(), unavailable)
}
