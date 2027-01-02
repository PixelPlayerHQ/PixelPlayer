package com.pixel.player.utils

/**
 * The limit that TtmlLyricsParser takes from the Android object of this name. That one also holds
 * the import checks with their Android strings, so the file itself can't be shared yet.
 */
internal object LyricsImportSecurity {
    const val MAX_TTML_FILE_BYTES = 1024 * 1024
}
