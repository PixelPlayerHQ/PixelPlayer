package com.pixel.player.presentation.viewmodel

import androidx.compose.runtime.Immutable
import com.pixel.player.data.model.Song
import com.pixel.player.data.playlist.nlp.MixReason
import kotlinx.collections.immutable.ImmutableList

/** A generated selection has no playback or persistence effect until an action is chosen. */
@Immutable
data class MixPreview(
    val requestId: Long,
    val request: String,
    val suggestedName: String,
    val songs: ImmutableList<Song>,
    val requestedCount: Int?,
    val isDailyMix: Boolean,
    /** Why each song was picked, by song id, for "Why this song?". */
    val reasons: Map<String, List<MixReason>> = emptyMap(),
    val savedName: String? = null,
)
