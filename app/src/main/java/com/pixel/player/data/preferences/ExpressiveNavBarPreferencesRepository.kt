package com.pixel.player.data.preferences

import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Options of [NavBarStyle.EXPRESSIVE]. The other styles ignore them. */
@Immutable
data class ExpressiveNavBarPreferences(
    val collapseOnScroll: Boolean = true,
    /** Wins over [collapseOnScroll]. */
    val alwaysCollapsed: Boolean = false
)

@Singleton
class ExpressiveNavBarPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    private object Keys {
        val COLLAPSE_ON_SCROLL = booleanPreferencesKey("expressive_nav_bar_collapse_on_scroll")
        val ALWAYS_COLLAPSED = booleanPreferencesKey("expressive_nav_bar_always_collapsed")
    }

    val preferencesFlow: Flow<ExpressiveNavBarPreferences> = dataStore.data.map { preferences ->
        ExpressiveNavBarPreferences(
            collapseOnScroll = preferences[Keys.COLLAPSE_ON_SCROLL] ?: true,
            alwaysCollapsed = preferences[Keys.ALWAYS_COLLAPSED] ?: false
        )
    }.distinctUntilChanged()

    suspend fun setPreferences(value: ExpressiveNavBarPreferences) {
        dataStore.edit { preferences ->
            preferences[Keys.COLLAPSE_ON_SCROLL] = value.collapseOnScroll
            preferences[Keys.ALWAYS_COLLAPSED] = value.alwaysCollapsed
        }
    }
}
