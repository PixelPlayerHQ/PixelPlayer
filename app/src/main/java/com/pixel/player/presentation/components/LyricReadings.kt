package com.pixel.player.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.utils.MultiLangRomanizer
import com.pixel.player.utils.OnDemandIpadicTokenizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The sung text of each line, or its backing vocals when only those are sung, as the plain view
 * shows it. Synced lyrics and their plain lines share the same indices.
 */
private fun Lyrics.sungLines(): List<String> {
    val timed = synced
    return if (timed.isNullOrEmpty()) {
        plain.orEmpty().map(::sanitizeLyricLineText)
    } else {
        timed.map { sanitizeLyricLineText(it.line.ifBlank { it.background?.text.orEmpty() }) }
    }
}

/** Whether any sung line is written in a script the app can romanize. */
internal fun Lyrics.canBeRomanized(): Boolean =
    sungLines().any(MultiLangRomanizer::isScriptThatNeedsRomanization)

/**
 * The romanized reading of each line of [lyrics], or null while it is being worked out or not
 * [enabled]. One list serves the synced and the plain view. Japanese needs a large dictionary, so
 * showing lyrics only loads it while [enabled]; they are read again once it has been downloaded.
 */
@Composable
internal fun rememberLyricReadings(lyrics: Lyrics?, enabled: Boolean): List<String?>? {
    val dictionaryInstalledNow by OnDemandIpadicTokenizer.installedNow.collectAsStateWithLifecycle()
    var readings by remember(lyrics) { mutableStateOf<List<String?>?>(null) }
    LaunchedEffect(lyrics, enabled, dictionaryInstalledNow) {
        readings = if (enabled && lyrics != null) {
            withContext(Dispatchers.Default) { MultiLangRomanizer.romanizeLines(lyrics.sungLines()) }
        } else {
            null
        }
    }
    return readings
}

/**
 * These lines with their [readings], drawn under the main text of each. The synced view has no
 * place for the reading of backing vocals, so a line of only those gets none.
 */
internal fun List<SyncedLine>.withReadings(readings: List<String?>?): List<SyncedLine> {
    if (readings == null) return this
    return mapIndexed { index, line ->
        if (line.line.isBlank()) line else line.copy(romanization = readings.getOrNull(index))
    }
}
