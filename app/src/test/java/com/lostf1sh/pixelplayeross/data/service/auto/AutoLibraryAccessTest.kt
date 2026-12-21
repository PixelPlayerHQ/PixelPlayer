package com.lostf1sh.pixelplayeross.data.service.auto

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class AutoLibraryAccessTest {

    private val ownPackage = "com.lostf1sh.pixelplayeross"

    @Test
    fun `controllers the system trusts may browse`() {
        assertThat(AutoLibraryAccess.canBrowseLibrary("com.android.bluetooth", isTrusted = true, ownPackage))
            .isTrue()
    }

    @Test
    fun `the app itself may browse`() {
        assertThat(AutoLibraryAccess.canBrowseLibrary(ownPackage, isTrusted = false, ownPackage)).isTrue()
    }

    @Test
    fun `car hosts may browse without being trusted`() {
        listOf(
            "com.google.android.projection.gearhead",
            "com.android.car.media",
            "com.google.android.car.media",
        ).forEach { carHost ->
            assertThat(AutoLibraryAccess.canBrowseLibrary(carHost, isTrusted = false, ownPackage)).isTrue()
        }
    }

    @Test
    fun `other apps may not browse`() {
        assertThat(AutoLibraryAccess.canBrowseLibrary("com.example.reader", isTrusted = false, ownPackage))
            .isFalse()
        assertThat(AutoLibraryAccess.canBrowseLibrary("$ownPackage.fake", isTrusted = false, ownPackage))
            .isFalse()
    }
}
