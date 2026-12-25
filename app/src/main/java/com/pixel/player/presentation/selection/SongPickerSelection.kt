package com.pixel.player.presentation.selection

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.collections.immutable.PersistentSet
import kotlinx.collections.immutable.minus
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.plus
import kotlinx.collections.immutable.toPersistentSet

/** The songs ticked in a song picker. Can be changed from any thread. */
@Stable
class SongPickerSelection(initialIds: Collection<String> = emptyList()) {

    // This kind of persistent set keeps the order in which its elements were added.
    private var picked: PersistentSet<String> by mutableStateOf(initialIds.toPersistentSet())

    /** The ids in the order they were ticked; a song ticked again goes to the end. */
    val ids: Set<String> get() = picked

    operator fun contains(songId: String): Boolean = songId in picked

    fun set(songId: String, isPicked: Boolean) = change { if (isPicked) it + songId else it - songId }

    fun addAll(songIds: Iterable<String>) = change { it + songIds }

    fun retainAll(songIds: Set<String>) = change { current -> current - current.filterNot { it in songIds } }

    fun clear() = change { persistentSetOf() }

    private inline fun change(transform: (PersistentSet<String>) -> PersistentSet<String>) {
        synchronized(this) { picked = transform(picked) }
    }
}
