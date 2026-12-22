package com.lostf1sh.pixelplayeross.data.navidrome

import com.lostf1sh.pixelplayeross.di.DispatcherProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import java.io.File
import kotlin.coroutines.ContinuationInterceptor

/**
 * A loader that calls [open] on [scope]'s dispatcher. By default it isn't known whether an account
 * is saved, as after an update from a version without [NavidromeAccountPresence].
 */
internal fun accountsLoader(
    scope: CoroutineScope,
    presence: NavidromeAccountPresence = NavidromeAccountPresence { File("no-such-directory/has_accounts") },
    open: () -> NavidromeAccounts
): NavidromeAccountsLoader {
    val dispatcher = scope.coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
    return NavidromeAccountsLoader(
        accounts = { open() },
        presence = presence,
        dispatchers = object : DispatcherProvider {
            override val main: CoroutineDispatcher = dispatcher
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
        },
        appScope = scope
    )
}
