package com.lostf1sh.pixelplayeross.data.navidrome.model

import android.os.Parcelable
import androidx.compose.runtime.Immutable
import kotlinx.parcelize.Parcelize

/** An OpenSubsonic `artists`/`albumArtists` entry on a song. */
@Immutable
@Parcelize
data class NavidromeArtistRef(
    val id: String?,
    val name: String
) : Parcelable

/** OpenSubsonic `replayGain` values in dB (gains/base/fallback) and linear peaks; null when not reported. */
@Immutable
@Parcelize
data class NavidromeReplayGain(
    val trackGain: Float? = null,
    val albumGain: Float? = null,
    val trackPeak: Float? = null,
    val albumPeak: Float? = null,
    val baseGain: Float? = null,
    val fallbackGain: Float? = null
) : Parcelable
