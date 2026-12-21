package com.lostf1sh.pixelplayeross.data.service.auto

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build

/**
 * Who may browse and search the library and start browse ids or voice requests. Plain playback
 * control through the media session stays open to every controller.
 */
internal object AutoLibraryAccess {
    const val ANDROID_AUTO_PACKAGE = "com.google.android.projection.gearhead"
    const val AOSP_CAR_MEDIA_PACKAGE = "com.android.car.media"
    const val GOOGLE_CAR_MEDIA_PACKAGE = "com.google.android.car.media"

    /** Android Auto and the Android Automotive OS media hosts (AOSP and Google builds). */
    val CAR_HOST_PACKAGES: Set<String> = setOf(
        ANDROID_AUTO_PACKAGE,
        AOSP_CAR_MEDIA_PACKAGE,
        GOOGLE_CAR_MEDIA_PACKAGE,
    )

    private val AAOS_HOST_PACKAGES: Set<String> = setOf(
        AOSP_CAR_MEDIA_PACKAGE,
        GOOGLE_CAR_MEDIA_PACKAGE,
    )

    /**
     * Official Google release signing certificate SHA-256 digests for Android Auto
     * (`com.google.android.projection.gearhead`, original and rotated keys from AOSP/UAMP).
     */
    internal val ANDROID_AUTO_RELEASE_CERT_SHA256: List<ByteArray> = listOf(
        hexToBytes("fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf"),
        hexToBytes("1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295"),
    )

    /**
     * Verifies whether a controller may browse/search the library or resume the saved queue.
     *
     * Car host packages are verified by caller UID against [PackageManager] (`FLAG_SYSTEM` /
     * `FLAG_UPDATED_SYSTEM_APP` or pinned Google Android Auto release signing certificates),
     * preventing spoofing by unprivileged apps claiming an uninstalled car host package name.
     */
    fun canBrowseLibrary(
        context: Context,
        packageName: String,
        uid: Int,
        isTrusted: Boolean,
    ): Boolean {
        val pm = context.packageManager
        val ownPackageName = context.packageName
        val ownUid = context.applicationInfo.uid
        return canBrowseLibrary(
            packageName = packageName,
            uid = uid,
            isTrusted = isTrusted,
            ownPackageName = ownPackageName,
            ownUid = ownUid,
            uidOwnsPackage = { callerUid, pkg ->
                runCatching { pm.getPackagesForUid(callerUid)?.contains(pkg) == true }
                    .getOrDefault(false)
            },
            isSystemApp = { pkg ->
                runCatching {
                    val flags = pm.getApplicationInfo(pkg, 0).flags
                    (flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
                }.getOrDefault(false)
            },
            hasSigningCertificate = { callerUid, certSha256 ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    runCatching {
                        pm.hasSigningCertificate(callerUid, certSha256, PackageManager.CERT_INPUT_SHA256)
                    }.getOrDefault(false)
                } else {
                    false
                }
            },
        )
    }

    /**
     * Pure decision function for [canBrowseLibrary], testable without Android [PackageManager].
     *
     * @param isTrusted Media3's `ControllerInfo.isTrusted`: the system, System UI media
     *   resumption and Bluetooth controllers.
     */
    internal fun canBrowseLibrary(
        packageName: String,
        uid: Int,
        isTrusted: Boolean,
        ownPackageName: String,
        ownUid: Int,
        uidOwnsPackage: (Int, String) -> Boolean,
        isSystemApp: (String) -> Boolean,
        hasSigningCertificate: (Int, ByteArray) -> Boolean,
    ): Boolean {
        if (isTrusted) return true
        if (packageName == ownPackageName && uid == ownUid) return true
        if (packageName !in CAR_HOST_PACKAGES) return false
        if (uid <= 0 || !uidOwnsPackage(uid, packageName)) return false

        return when (packageName) {
            ANDROID_AUTO_PACKAGE ->
                isSystemApp(packageName) ||
                    ANDROID_AUTO_RELEASE_CERT_SHA256.any { cert -> hasSigningCertificate(uid, cert) }
            in AAOS_HOST_PACKAGES -> isSystemApp(packageName)
            else -> false
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "Certificate digest must have even hex length" }
        return ByteArray(hex.length / 2) { index ->
            val i = index * 2
            ((hex[i].digitToInt(16) shl 4) or hex[i + 1].digitToInt(16)).toByte()
        }
    }
}
