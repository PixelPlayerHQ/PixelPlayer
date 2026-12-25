package com.pixel.player.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.worker.SyncManager
import com.pixel.player.di.AppScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@HiltViewModel
class ExcludedDirectoriesViewModel @Inject constructor(
    userPreferencesRepository: UserPreferencesRepository,
    private val syncManager: SyncManager,
    @ApplicationContext context: Context,
    @AppScope private val appScope: CoroutineScope
) : ViewModel() {

    val explorer = FileExplorerStateHolder(userPreferencesRepository, viewModelScope, context)

    private var hasPendingRuleChanges = false
    private var latestRuleUpdate: Job? = null

    // Directory rules are committed as the user leaves the screen, which pops the destination and
    // clears this view model in the same frame. Running the write and the follow-up rescan on the
    // application scope keeps them from being cancelled halfway, which would drop the user's
    // exclusions.
    fun toggleDirectoryAllowed(file: File) {
        hasPendingRuleChanges = true
        latestRuleUpdate = appScope.launch(Dispatchers.Main.immediate) {
            explorer.toggleDirectoryAllowed(file)
        }
    }

    fun applyPendingRuleChanges() {
        if (!hasPendingRuleChanges) return
        hasPendingRuleChanges = false
        val pendingUpdate = latestRuleUpdate
        appScope.launch {
            pendingUpdate?.join()
            syncManager.forceRefresh()
        }
    }

    // A system Back or predictive-back swipe at the explorer root pops the destination
    // without going through Done; committing here keeps that exit path from losing changes.
    override fun onCleared() {
        applyPendingRuleChanges()
        super.onCleared()
    }
}
