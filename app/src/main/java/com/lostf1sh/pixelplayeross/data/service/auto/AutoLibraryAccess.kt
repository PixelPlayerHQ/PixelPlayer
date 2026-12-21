package com.lostf1sh.pixelplayeross.data.service.auto

/**
 * Who may browse and search the library and start browse ids or voice requests. Plain playback
 * control through the media session stays open to every controller.
 */
internal object AutoLibraryAccess {
    /** Android Auto and the Android Automotive OS media hosts (AOSP and Google builds). */
    val CAR_HOST_PACKAGES: Set<String> = setOf(
        "com.google.android.projection.gearhead",
        "com.android.car.media",
        "com.google.android.car.media",
    )

    /**
     * @param isTrusted Media3's `ControllerInfo.isTrusted`: the system, System UI media
     *   resumption and Bluetooth controllers.
     */
    fun canBrowseLibrary(packageName: String, isTrusted: Boolean, ownPackageName: String): Boolean =
        isTrusted || packageName == ownPackageName || packageName in CAR_HOST_PACKAGES
}
