package com.lostf1sh.pixelplayeross.presentation.settings.icons

import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

class AppIconTest {

    @Test
    fun `fresh install shows the default icon`() {
        assertThat(resolveAppIcon { COMPONENT_ENABLED_STATE_DEFAULT }).isEqualTo(AppIcon.DEFAULT)
    }

    @Test
    fun `an enabled alternate wins over the default`() {
        // Interrupted pre-Android 13 switch: the alternate was enabled, the default not yet disabled.
        val states = mapOf(AppIcon.RETRO to COMPONENT_ENABLED_STATE_ENABLED)

        val current = resolveAppIcon { states[it] ?: COMPONENT_ENABLED_STATE_DEFAULT }

        assertThat(current).isEqualTo(AppIcon.RETRO)
    }

    @Test
    fun `an explicitly disabled alternate is not reported`() {
        val states = mapOf(AppIcon.VINYL to COMPONENT_ENABLED_STATE_DISABLED)

        val current = resolveAppIcon { states[it] ?: COMPONENT_ENABLED_STATE_DEFAULT }

        assertThat(current).isEqualTo(AppIcon.DEFAULT)
    }

    @ParameterizedTest
    @EnumSource(AppIcon::class)
    fun `applying the states for an icon makes it the only launcher entry`(selected: AppIcon) {
        val states = appIconComponentStates(selected).toMap()

        val enabled = AppIcon.entries.filter { icon ->
            when (states.getValue(icon)) {
                COMPONENT_ENABLED_STATE_ENABLED -> true
                COMPONENT_ENABLED_STATE_DEFAULT -> icon.enabledInManifest
                else -> false
            }
        }
        assertThat(enabled).containsExactly(selected)
        assertThat(resolveAppIcon { states.getValue(it) }).isEqualTo(selected)
    }

    @ParameterizedTest
    @EnumSource(AppIcon::class)
    fun `the selected alias is applied before any alias is disabled`(selected: AppIcon) {
        val states = appIconComponentStates(selected)

        assertThat(states.first().first).isEqualTo(selected)
        assertThat(states.map { it.first }).containsExactlyElementsIn(AppIcon.entries)
    }

    @Test
    fun `choosing the default again restores install-time component states`() {
        val states = appIconComponentStates(AppIcon.DEFAULT)

        assertThat(states.map { it.second }.distinct()).containsExactly(COMPONENT_ENABLED_STATE_DEFAULT)
    }
}
