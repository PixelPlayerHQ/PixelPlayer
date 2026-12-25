package com.pixel.player.presentation.screens

/**
 * Whether the app opens on the setup wizard; null until [isSetupComplete] has been read. Only
 * access to the audio files is required: playback works without notifications.
 */
internal fun shouldShowSetup(
    isSetupComplete: Boolean?,
    hasAudioPermission: Boolean,
    isBenchmark: Boolean
): Boolean? = when {
    isBenchmark -> false
    isSetupComplete == null -> null
    else -> !isSetupComplete || !hasAudioPermission
}

/** Whether the wizard may move on from [page]. */
internal fun isPermissionGateSatisfied(page: SetupPage, hasAudioPermission: Boolean): Boolean =
    page != SetupPage.MediaPermission || hasAudioPermission

/** First page between the two that still holds the wizard back, or null when the way is clear. */
internal fun firstBlockedForwardPageIndex(
    pages: List<SetupPage>,
    fromPageIndex: Int,
    toPageIndex: Int,
    hasAudioPermission: Boolean
): Int? = (fromPageIndex until toPageIndex).firstOrNull { pageIndex ->
    !isPermissionGateSatisfied(pages[pageIndex], hasAudioPermission)
}

/**
 * Whether only the system settings can still grant a permission. [granted] is null when the
 * request was interrupted. Android stops showing the dialog after two refusals; before the first
 * request it reports the same [canAskAgain], so this may only be asked about a returned result.
 */
internal fun needsSystemSettings(granted: Boolean?, canAskAgain: Boolean): Boolean =
    granted == false && !canAskAgain

/**
 * Whether a request that [looksBlocked] (see [needsSystemSettings]) really is. Closing the dialog
 * without an answer gives the same result, unless Android [couldAskAgain] before this request:
 * then it was the second refusal. Otherwise only a second such result in a row tells.
 */
internal fun isBlockedForGood(looksBlocked: Boolean, couldAskAgain: Boolean, lookedBlockedBefore: Boolean): Boolean =
    looksBlocked && (couldAskAgain || lookedBlockedBefore)
