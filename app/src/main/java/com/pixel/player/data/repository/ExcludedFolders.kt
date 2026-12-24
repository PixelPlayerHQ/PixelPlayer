package com.pixel.player.data.repository

import com.pixel.player.utils.DirectoryRuleResolver
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/**
 * Those of [libraryFolders] that the folder rules exclude. Follows both the rules and the library:
 * a running scan that started with older rules can still add songs in a folder excluded since.
 * Without exclusions the library isn't observed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun excludedFolders(
    allowed: Flow<Set<String>>,
    blocked: Flow<Set<String>>,
    libraryFolders: () -> Flow<List<String>>
): Flow<Set<String>> = combine(allowed, blocked, ::Pair)
    .flatMapLatest { (allowedFolders, blockedFolders) ->
        if (blockedFolders.isEmpty()) return@flatMapLatest flowOf(emptySet())
        val rules = DirectoryRuleResolver(allowedFolders, blockedFolders)
        libraryFolders().map { folders -> folders.filterTo(HashSet()) { rules.isBlocked(it) } }
    }
    .distinctUntilChanged()
