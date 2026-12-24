package com.pixel.player.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.playlist.nlp.MixReason
import com.pixel.player.data.playlist.nlp.MoodProfile
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.titleLabel

/**
 * Shows "Why this song?" for a queued song Keep playing added; returns the stable handler that
 * opens it. [reasonsFor] is read only when the dialog opens, so the queue never observes reasons.
 */
@Composable
fun rememberWhyThisSong(reasonsFor: (String) -> List<MixReason>?): (Song) -> Unit {
    var shown by remember { mutableStateOf<Song?>(null) }
    shown?.let { song ->
        val reasons = remember(song.id) { reasonsFor(song.id) }
        if (reasons != null) WhyThisSongDialog(song, reasons, onDismiss = { shown = null })
    }
    return remember { { song: Song -> shown = song } }
}

/**
 * "Why this song?": the reasons a generated mix or Keep playing picked [song]. Null [reasons] are
 * still loading; empty ones could not be loaded.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WhyThisSongDialog(song: Song, reasons: List<MixReason>?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
        title = { Text(stringResource(R.string.why_this_song_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(
                    stringResource(R.string.why_this_song_song, titleLabel(song.title), artistLabel(song.displayArtist)),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (reasons == null) {
                    LoadingIndicator(Modifier.align(Alignment.CenterHorizontally))
                } else if (reasons.isEmpty()) {
                    Text(stringResource(R.string.why_this_song_failed), style = MaterialTheme.typography.bodyMedium)
                }
                reasons?.forEach { reason ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            reason.icon(),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(reason.text(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.why_this_song_dismiss)) } },
    )
}

@Composable
private fun MixReason.text(): String = when (this) {
    is MixReason.RequestedArtist -> stringResource(R.string.why_reason_requested_artist, artist)
    is MixReason.SimilarArtist -> stringResource(R.string.why_reason_similar_artist, artist)
    is MixReason.MatchedGenre -> stringResource(R.string.why_reason_genre, genre)
    is MixReason.Era -> stringResource(R.string.why_reason_era, year)
    is MixReason.Mood -> stringResource(
        when (mood) {
            MoodProfile.CHILL -> R.string.why_reason_mood_chill
            MoodProfile.WORKOUT -> R.string.why_reason_mood_workout
            MoodProfile.SAD -> R.string.why_reason_mood_sad
            MoodProfile.HAPPY -> R.string.why_reason_mood_happy
            else -> R.string.why_reason_mood_generic
        },
    )
    is MixReason.Tempo -> stringResource(R.string.why_reason_tempo, bpm)
    MixReason.MatchedWords -> stringResource(R.string.why_reason_words)
    MixReason.Liked -> stringResource(R.string.why_reason_liked)
    is MixReason.PlayedOften -> pluralStringResource(R.plurals.why_reason_played_often, plays, plays)
    MixReason.NotPlayedYet -> stringResource(R.string.why_reason_not_played)
    MixReason.RecentlyAdded -> stringResource(R.string.why_reason_recently_added)
    is MixReason.FrequentArtist -> stringResource(R.string.why_reason_frequent_artist, artist)
    is MixReason.FrequentGenre -> stringResource(R.string.why_reason_frequent_genre, genre)
    is MixReason.SameArtistAs -> stringResource(R.string.why_reason_same_artist, seedTitle)
    is MixReason.SameGenreAs -> stringResource(R.string.why_reason_same_genre, seedTitle, genre)
    is MixReason.SameEraAs -> stringResource(R.string.why_reason_same_era, seedTitle, year)
    is MixReason.ServerSimilar -> stringResource(R.string.why_reason_server_similar, seedTitle)
    MixReason.RoundsOut -> stringResource(R.string.why_reason_rounds_out)
}

private fun MixReason.icon(): ImageVector = when (this) {
    is MixReason.RequestedArtist, is MixReason.SimilarArtist, is MixReason.SameArtistAs,
    is MixReason.FrequentArtist -> Icons.Rounded.Person
    is MixReason.MatchedGenre, is MixReason.SameGenreAs, is MixReason.FrequentGenre -> Icons.Rounded.Category
    is MixReason.Era, is MixReason.SameEraAs -> Icons.Rounded.Today
    is MixReason.Mood -> Icons.Rounded.Mood
    is MixReason.Tempo -> Icons.Rounded.Speed
    MixReason.MatchedWords -> Icons.Rounded.Search
    MixReason.Liked -> Icons.Rounded.Favorite
    is MixReason.PlayedOften -> Icons.Rounded.History
    MixReason.NotPlayedYet, MixReason.RecentlyAdded -> Icons.Rounded.NewReleases
    is MixReason.ServerSimilar -> Icons.Rounded.Dns
    MixReason.RoundsOut -> Icons.Rounded.MusicNote
}
