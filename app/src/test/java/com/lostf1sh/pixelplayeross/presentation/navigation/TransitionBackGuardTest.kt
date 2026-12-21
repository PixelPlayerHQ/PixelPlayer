package com.lostf1sh.pixelplayeross.presentation.navigation

import androidx.activity.OnBackPressedCallback
import androidx.activity.OnBackPressedDispatcher
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TransitionBackGuardTest {
    private val events = mutableListOf<String>()
    private val dispatcher = OnBackPressedDispatcher { events += "leave app" }
    private val guard = TransitionBackGuard()

    /** Stands in for NavHost: pops and reports the new destination like its listener would. */
    private fun installNavHost(entries: ArrayDeque<LifecycleRegistry>) {
        dispatcher.addCallback(object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                entries.removeLast()
                events += "pop"
                // The popped-to destination stays STARTED until its pop transition ends.
                val current = entries.last()
                current.currentState = Lifecycle.State.STARTED
                guard.observe(current)
            }
        })
        dispatcher.addCallback(guard.callback)
        guard.observe(entries.last())
    }

    @Test
    fun `back while the destination is settling is consumed`() {
        val detail = entry(Lifecycle.State.STARTED)
        installNavHost(ArrayDeque(listOf(entry(Lifecycle.State.CREATED), detail)))

        dispatcher.onBackPressed()

        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun `consecutive back presses before the transition settles pop only once`() {
        val settings = entry(Lifecycle.State.CREATED)
        val category = entry(Lifecycle.State.CREATED)
        installNavHost(ArrayDeque(listOf(settings, category, entry(Lifecycle.State.RESUMED))))

        repeat(4) { dispatcher.onBackPressed() }
        assertEquals(listOf("pop"), events)

        category.currentState = Lifecycle.State.RESUMED
        dispatcher.onBackPressed()

        assertEquals(listOf("pop", "pop"), events)
    }

    @Test
    fun `back from a resumed destination reaches the navigation host`() {
        installNavHost(ArrayDeque(listOf(entry(Lifecycle.State.CREATED), entry(Lifecycle.State.RESUMED))))

        dispatcher.onBackPressed()

        assertEquals(listOf("pop"), events)
    }

    @Test
    fun `disposed guard no longer consumes back`() {
        installNavHost(ArrayDeque(listOf(entry(Lifecycle.State.CREATED), entry(Lifecycle.State.STARTED))))

        guard.dispose()
        dispatcher.onBackPressed()

        assertEquals(listOf("pop"), events)
    }

    private fun entry(state: Lifecycle.State): LifecycleRegistry {
        val owner = object : LifecycleOwner {
            val registry = LifecycleRegistry.createUnsafe(this)
            override val lifecycle: Lifecycle get() = registry
        }
        return owner.registry.apply { currentState = state }
    }
}
