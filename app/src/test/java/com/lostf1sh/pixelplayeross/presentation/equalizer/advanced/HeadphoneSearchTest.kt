package com.lostf1sh.pixelplayeross.presentation.equalizer.advanced

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.equalizer.AutoEqEntry
import org.junit.jupiter.api.Test

class HeadphoneSearchTest {

    private val entries = listOf("Sennheiser HD 650", "Sennheiser HD 600", "Sony WH-1000XM4").map {
        AutoEqEntry(name = it, source = "oratory1990", rig = "over-ear", recommended = true, preampDb = -6.0, filters = "P:1000:1.0:1.0")
    }
    private val keys = entries.map { HeadphoneCorrectionViewModel.searchKey(it.name) }

    private fun names(query: String) = HeadphoneCorrectionViewModel.search(entries, keys, query).map { it.name }

    @Test
    fun search_ignoresCaseSpacingAndPunctuation() {
        assertThat(names("hd650")).containsExactly("Sennheiser HD 650")
        assertThat(names("SONY wh1000")).containsExactly("Sony WH-1000XM4")
    }

    @Test
    fun search_needsEveryWord_andShowsEverythingForABlankQuery() {
        assertThat(names("sennheiser 600")).containsExactly("Sennheiser HD 600")
        assertThat(names("sennheiser sony")).isEmpty()
        assertThat(names("  ")).hasSize(entries.size)
    }
}
