package com.pixel.player.utils

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalResources
import com.pixel.player.R

/*
 * Names from the library as they are shown to the user. A song without a tag is stored under a fixed
 * placeholder, which artist ids, album grouping and statistics rely on, so it is only translated
 * here. Every other name, an empty one too, comes back unchanged.
 */

/** What MediaStore reports for a missing tag. */
private const val MEDIA_STORE_PLACEHOLDER = "<unknown>"

fun Resources.titleLabel(title: String): String = label(title, "Unknown Title", R.string.unknown_song_title)

fun Resources.artistLabel(artist: String): String = label(artist, "Unknown Artist", R.string.unknown_artist)

fun Resources.albumLabel(album: String): String = label(album, "Unknown Album", R.string.unknown_album)

fun Resources.genreLabel(genre: String): String =
    if (GenreParser.isUnknown(genre)) getString(R.string.unknown_genre) else genre

private fun Resources.label(name: String, placeholder: String, @StringRes text: Int): String =
    if (name.equals(placeholder, ignoreCase = true) || name.equals(MEDIA_STORE_PLACEHOLDER, ignoreCase = true)) {
        getString(text)
    } else {
        name
    }

@Composable
@ReadOnlyComposable
fun titleLabel(title: String): String = LocalResources.current.titleLabel(title)

@Composable
@ReadOnlyComposable
fun artistLabel(artist: String): String = LocalResources.current.artistLabel(artist)

@Composable
@ReadOnlyComposable
fun albumLabel(album: String): String = LocalResources.current.albumLabel(album)

@Composable
@ReadOnlyComposable
fun genreLabel(genre: String): String = LocalResources.current.genreLabel(genre)
