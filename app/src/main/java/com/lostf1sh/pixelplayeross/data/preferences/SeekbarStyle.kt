package com.lostf1sh.pixelplayeross.data.preferences

/** How the full player draws its seek bar. */
enum class SeekbarStyle(val storageValue: String) {
    /** Material 3 Expressive wavy progress with a thumb. */
    WAVY("wavy"),

    /** Rounded bars from the decoded audio; falls back to [WAVY] when the audio isn't on the device. */
    WAVEFORM("waveform"),

    /** Flat bar without a handle that thickens while dragged. */
    FLAT("flat");

    companion object {
        val DEFAULT = WAVY

        fun fromStorage(value: String?): SeekbarStyle =
            entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}
