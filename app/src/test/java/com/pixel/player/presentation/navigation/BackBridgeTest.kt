package com.pixel.player.presentation.navigation

import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEvent
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventHandler
import androidx.navigationevent.NavigationEventInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BackBridgeTest {

    private class Recorder(enabled: Boolean = true) :
        NavigationEventHandler<NavigationEventInfo>(NavigationEventInfo.None, isBackEnabled = enabled) {
        val seen = mutableListOf<String>()
        override fun onBackStarted(event: NavigationEvent) { seen += "start ${event.progress}" }
        override fun onBackProgressed(event: NavigationEvent) { seen += "progress ${event.progress} edge ${event.swipeEdge}" }
        override fun onBackCompleted() { seen += "complete" }
        override fun onBackCancelled() { seen += "cancel" }
    }

    private val system = DirectNavigationEventInput()
    private val outer = NavigationEventDispatcher().also { it.addInput(system) }
    private val bridge = BackBridge(.5f).also { outer.addHandler(it.handler) }

    private fun event(progress: Float) = NavigationEvent(swipeEdge = NavigationEvent.EDGE_LEFT, progress = progress)

    @Test
    fun `a full drag reaches NavHost as half and leaves the rest for the commit`() {
        val navHost = Recorder().also { bridge.navigationEventDispatcher.addHandler(it) }

        system.backStarted(event(0f))
        system.backProgressed(event(1f))
        system.backCompleted()

        assertEquals(listOf("start 0.0", "progress 0.5 edge ${NavigationEvent.EDGE_LEFT}", "complete"), navHost.seen)
    }

    @Test
    fun `back is only taken while NavHost can pop`() {
        assertFalse(bridge.handler.isBackEnabled)
        val navHost = Recorder().also { bridge.navigationEventDispatcher.addHandler(it) }
        assertTrue(bridge.handler.isBackEnabled)
        navHost.isBackEnabled = false
        assertFalse(bridge.handler.isBackEnabled)
    }

    @Test
    fun `a gesture that outlives its popup is ignored`() {
        val popup = Recorder().also { outer.addHandler(it) }
        system.backStarted(event(0f))
        outer.removeInput(system)

        system.backProgressed(event(.5f))
        system.backCompleted()

        assertFalse("complete" in popup.seen)
    }

    @Test
    fun `a handler inside a destination comes before NavHost`() {
        val navHost = Recorder().also { bridge.navigationEventDispatcher.addHandler(it) }
        val screen = Recorder().also { outer.addHandler(it) }

        system.backStarted(event(0f))
        system.backCompleted()

        assertEquals(listOf("start 0.0", "complete"), screen.seen)
        assertTrue(navHost.seen.isEmpty())
    }
}
