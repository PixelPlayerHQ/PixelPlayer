package com.pixel.player.desktop.ui.servers

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pixel.player.desktop.server.ServerException
import com.pixel.player.desktop.server.ServerKind
import com.pixel.player.desktop.server.ServerLogin
import com.pixel.player.desktop.server.ServerProblem
import com.pixel.player.desktop.server.Servers
import com.pixel.player.desktop.server.TestedLogin
import com.pixel.player.desktop.ui.Strings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * What is typed into the dialog and what came out of the last test. A result counts only for the
 * very values that were tested, so that any edit takes it away.
 */
@Stable
internal class LoginForm(
    dialog: ServerDialog.Login,
    private val servers: Servers,
    private val scope: CoroutineScope,
    private val onFinish: suspend (TestedLogin) -> Unit,
) {
    private val server = dialog.server
    var kind: ServerKind by mutableStateOf(server?.kind ?: ServerKind.Subsonic)
    val address = TextFieldState(server?.url.orEmpty())
    val userName = TextFieldState(server?.userName.orEmpty())
    val password = TextFieldState()

    private var last: Check? by mutableStateOf(null)
    private var work: Job? = null

    /** What is true of the values in the fields. Null when they were not tested. */
    val check: Check? get() = last?.takeIf { it.login == login() }

    /** True for a moment after a good test, while the server is kept. */
    var isFinishing: Boolean by mutableStateOf(false)
        private set

    val isReady: Boolean get() = check is Check.Passed && !isFinishing

    private fun login() = ServerLogin(kind, address.text.toString().trim(), userName.text.toString().trim(), password.text.toString())

    fun test() {
        val login = login()
        if (isFinishing || check.let { it is Check.Running || it is Check.Passed }) return
        drop()
        if (login.address.isEmpty()) return refuse(login, Strings.problem(ServerProblem.InvalidAddress))
        if (login.userName.isEmpty() || login.password.isEmpty()) return refuse(login, Strings.EnterLogin)
        last = Check.Running(login)
        work = scope.launch {
            try {
                last = Check.Passed(login, servers.test(login, replacing = server?.id ?: 0))
            } catch (e: ServerException) {
                refuse(login, Strings.problem(e.problem))
            }
        }
    }

    fun finish() {
        val passed = check as? Check.Passed ?: return
        if (isFinishing) return
        isFinishing = true
        work = scope.launch {
            try {
                onFinish(passed.tested)
                last = null
            } catch (e: ServerException) {
                drop()
                refuse(passed.login, Strings.problem(e.problem))
            } finally {
                isFinishing = false
            }
        }
    }

    /** What Return does. */
    fun submit() = if (isReady) finish() else test()

    /** Ends the session of a test that is not used. */
    fun close() {
        if (!isFinishing) drop()
    }

    private fun drop() {
        work?.cancel()
        (last as? Check.Passed)?.let { servers.discard(it.tested) }
        last = null
    }

    private fun refuse(login: ServerLogin, reason: String) {
        last = Check.Refused(login, reason)
    }

    sealed interface Check {
        val login: ServerLogin

        class Running(override val login: ServerLogin) : Check
        class Passed(override val login: ServerLogin, val tested: TestedLogin) : Check
        class Refused(override val login: ServerLogin, val reason: String) : Check
    }
}
