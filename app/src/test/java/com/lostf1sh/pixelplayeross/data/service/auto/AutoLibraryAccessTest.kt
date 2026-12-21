package com.lostf1sh.pixelplayeross.data.service.auto

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AutoLibraryAccessTest {

    private val ownPackage = "com.lostf1sh.pixelplayeross"
    private val ownUid = 10123

    private fun check(
        packageName: String,
        uid: Int = 10999,
        isTrusted: Boolean = false,
        uidOwnsPackage: (Int, String) -> Boolean = { _, _ -> true },
        isSystemApp: (String) -> Boolean = { false },
        hasSigningCertificate: (Int, ByteArray) -> Boolean = { _, _ -> false },
    ): Boolean = AutoLibraryAccess.canBrowseLibrary(
        packageName = packageName,
        uid = uid,
        isTrusted = isTrusted,
        ownPackageName = ownPackage,
        ownUid = ownUid,
        uidOwnsPackage = uidOwnsPackage,
        isSystemApp = isSystemApp,
        hasSigningCertificate = hasSigningCertificate,
    )

    @Test
    fun `car host package set lists Android Auto and both AOSP and Google AAOS media hosts`() {
        assertThat(AutoLibraryAccess.CAR_HOST_PACKAGES).containsExactly(
            "com.google.android.projection.gearhead",
            "com.android.car.media",
            "com.google.android.car.media",
        )
    }

    @Test
    fun `controllers the system trusts may browse`() {
        assertThat(check("com.android.bluetooth", isTrusted = true)).isTrue()
    }

    @Test
    fun `the app itself may browse only with its own uid`() {
        assertThat(check(ownPackage, uid = ownUid, isTrusted = false)).isTrue()
        assertThat(check(ownPackage, uid = ownUid + 1, isTrusted = false)).isFalse()
    }

    @Test
    fun `Android Auto with official release certificate or system flag may browse`() {
        val originalCert = AutoLibraryAccess.ANDROID_AUTO_RELEASE_CERT_SHA256[0]
        val rotatedCert = AutoLibraryAccess.ANDROID_AUTO_RELEASE_CERT_SHA256[1]

        assertThat(
            check(
                packageName = AutoLibraryAccess.ANDROID_AUTO_PACKAGE,
                hasSigningCertificate = { _, cert -> cert.contentEquals(originalCert) },
            )
        ).isTrue()
        assertThat(
            check(
                packageName = AutoLibraryAccess.ANDROID_AUTO_PACKAGE,
                hasSigningCertificate = { _, cert -> cert.contentEquals(rotatedCert) },
            )
        ).isTrue()
        assertThat(
            check(
                packageName = AutoLibraryAccess.ANDROID_AUTO_PACKAGE,
                isSystemApp = { true },
            )
        ).isTrue()
    }

    @Test
    fun `spoofed Android Auto package without valid cert or system flag is rejected`() {
        assertThat(
            check(
                packageName = AutoLibraryAccess.ANDROID_AUTO_PACKAGE,
                isSystemApp = { false },
                hasSigningCertificate = { _, _ -> false },
            )
        ).isFalse()
    }

    @Test
    fun `AAOS media hosts require system app status and reject spoofed user apps`() {
        listOf("com.android.car.media", "com.google.android.car.media").forEach { aaosHost ->
            assertThat(check(aaosHost, isSystemApp = { true })).isTrue()
            assertThat(check(aaosHost, isSystemApp = { false })).isFalse()
        }
    }

    @Test
    fun `car host spoofing with mismatched caller uid is rejected`() {
        val originalCert = AutoLibraryAccess.ANDROID_AUTO_RELEASE_CERT_SHA256[0]
        assertThat(
            check(
                packageName = AutoLibraryAccess.ANDROID_AUTO_PACKAGE,
                uidOwnsPackage = { _, _ -> false },
                isSystemApp = { true },
                hasSigningCertificate = { _, cert -> cert.contentEquals(originalCert) },
            )
        ).isFalse()
        assertThat(
            check(
                packageName = "com.android.car.media",
                uid = -1,
                isSystemApp = { true },
            )
        ).isFalse()
    }

    @Test
    fun `other apps may not browse`() {
        assertThat(check("com.example.reader", isSystemApp = { true })).isFalse()
        assertThat(check("$ownPackage.fake", uid = ownUid)).isFalse()
    }
}
