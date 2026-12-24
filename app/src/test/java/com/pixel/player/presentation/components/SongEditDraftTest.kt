package com.pixel.player.presentation.components

import com.pixel.player.data.media.MetadataCleanupSuggestion
import com.pixel.player.data.model.Song
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class SongEditDraftTest {

    private val drafts = SongEditDraftViewModel()

    private fun song(id: String, title: String) = Song.emptySong().copy(id = id, title = title, artist = "Artist")

    @Test
    fun `an editor opened again on the same song goes on with what was typed`() {
        drafts.open(song("1", "One"), suggestion = null).form = drafts.draft!!.form.copy(title = "Typed")

        // The library row can change under the editor, for example when lyrics were found.
        val reopened = drafts.open(song("1", "One").copy(lyrics = "found"), suggestion = null)

        assertEquals("Typed", reopened.form.title)
    }

    @Test
    fun `another song starts with its own values and survives the first editor closing`() {
        val first = drafts.open(song("1", "One"), suggestion = null)
        first.form = first.form.copy(title = "Typed")

        val second = drafts.open(song("2", "Two"), suggestion = null)
        drafts.close(first)

        assertEquals("Two", second.form.title)
        assertSame(second, drafts.draft)
        drafts.close(second)
        assertNull(drafts.draft)
    }

    @Test
    fun `a cleanup suggestion fills only the fields it changes`() {
        val suggestion = MetadataCleanupSuggestion(title = "Clean", artist = null, album = null)

        val draft = drafts.open(song("1", "DIRTY"), suggestion)

        assertEquals("Clean", draft.form.title)
        assertEquals("Artist", draft.form.artist)
        assertEquals("DIRTY", draft.original.title)
    }
}
