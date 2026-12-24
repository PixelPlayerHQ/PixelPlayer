package com.pixel.player.presentation.components

import androidx.compose.foundation.focusGroup
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusEnterExitScope
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView

/**
 * Keeps keyboard focus out of content that stays composed while something covers or hides it. Focus
 * that is already inside has to be cleared by whoever changes [isReachable].
 *
 * Turning off `canFocus` here instead would not do: the items of a lazy list set it again.
 */
internal fun Modifier.focusReachableWhile(isReachable: () -> Boolean): Modifier = this
    .then(FocusReachabilityElement(isReachable))
    .focusGroup()

private data class FocusReachabilityElement(
    private val isReachable: () -> Boolean
) : ModifierNodeElement<FocusReachabilityNode>() {
    override fun create() = FocusReachabilityNode(isReachable)

    override fun update(node: FocusReachabilityNode) {
        node.isReachable = isReachable
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "focusReachableWhile"
    }
}

private class FocusReachabilityNode(
    var isReachable: () -> Boolean
) : Modifier.Node(), FocusPropertiesModifierNode, CompositionLocalConsumerModifierNode {

    override fun applyFocusProperties(focusProperties: FocusProperties) {
        focusProperties.onEnter = { if (!isReachable()) turnAway() }
    }

    /**
     * Tab tries the next item when one refuses the focus. The search for a first item, which
     * Android runs when a key is pressed after a touch, does not: it picks one item of the whole
     * window by position and gives up if that is refused, for every key press again. So it gets the
     * first reachable item instead.
     */
    private fun FocusEnterExitScope.turnAway() {
        val isStepwise = requestedFocusDirection == FocusDirection.Next ||
            requestedFocusDirection == FocusDirection.Previous
        val isFirstFocus = !isStepwise && !currentValueOf(LocalView).isFocused
        if (!isFirstFocus || !currentValueOf(LocalFocusManager).moveFocus(FocusDirection.Next)) {
            cancelFocusChange()
        }
    }
}
