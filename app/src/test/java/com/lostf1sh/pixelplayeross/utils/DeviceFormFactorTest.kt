package com.lostf1sh.pixelplayeross.utils

import android.content.res.Configuration
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class DeviceFormFactorTest {

    private fun formFactor(
        uiModeType: Int = Configuration.UI_MODE_TYPE_NORMAL,
        smallestWidthDp: Int = 411,
        hasHinge: Boolean = false,
        isPc: Boolean = false
    ) = deviceFormFactor(uiModeType, smallestWidthDp, hasHinge, isPc)

    @Test
    fun `large screen without a hinge is a tablet`() {
        assertThat(formFactor(smallestWidthDp = 800)).isEqualTo(DeviceFormFactor.Tablet)
    }

    @Test
    fun `unfolded foldable stays a phone`() {
        assertThat(formFactor(smallestWidthDp = 673, hasHinge = true)).isEqualTo(DeviceFormFactor.Phone)
    }

    @Test
    fun `television and desktop are devices whatever their width`() {
        assertThat(formFactor(uiModeType = Configuration.UI_MODE_TYPE_TELEVISION, smallestWidthDp = 540))
            .isEqualTo(DeviceFormFactor.Other)
        assertThat(formFactor(smallestWidthDp = 800, isPc = true)).isEqualTo(DeviceFormFactor.Other)
    }
}
