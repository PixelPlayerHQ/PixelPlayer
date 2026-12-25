package com.pixel.player.data.preferences

data class FullPlayerLoadingTweaks(
    val delayAll: Boolean = false,
    val delayAlbumCarousel: Boolean = true,
    val delaySongMetadata: Boolean = true,
    val delayProgressBar: Boolean = true,
    val delayControls: Boolean = true,
    val showPlaceholders: Boolean = true,
    val transparentPlaceholders: Boolean = false,
    val applyPlaceholdersOnClose: Boolean = false,
    val switchOnDragRelease: Boolean = true,
    val contentAppearThresholdPercent: Int = 98,
    val contentCloseThresholdPercent: Int = 0
) {
    val isAnyDelayEnabled: Boolean
        get() = delayAll || delayAlbumCarousel || delaySongMetadata || delayProgressBar || delayControls

    /** Whether the delayed parts follow the thresholds and not the end of the drag. */
    val usesThresholds: Boolean
        get() = isAnyDelayEnabled && showPlaceholders && !switchOnDragRelease
}
