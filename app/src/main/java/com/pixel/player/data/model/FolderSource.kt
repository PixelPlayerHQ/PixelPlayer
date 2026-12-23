package com.pixel.player.data.model

import androidx.annotation.StringRes
import com.pixel.player.R

enum class FolderSource(val storageKey: String, @StringRes val labelRes: Int) {
    INTERNAL("internal", R.string.storage_internal),
    SD_CARD("sd_card", R.string.presentation_batch_d_storage_sd_card);

    companion object {
        fun fromStorageKey(rawValue: String?): FolderSource =
            entries.firstOrNull { it.storageKey == rawValue } ?: INTERNAL
    }
}
