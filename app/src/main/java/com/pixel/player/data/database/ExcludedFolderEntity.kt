package com.pixel.player.data.database

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A folder with songs in the library that the folder rules exclude now. A sync takes those songs
 * out of the library, and [IN_INCLUDED_FOLDER] hides them until then.
 */
@Entity(tableName = "excluded_folders")
data class ExcludedFolderEntity(
    @PrimaryKey val path: String
)

/**
 * Condition on `songs` that leaves out the songs in excluded folders. It is a fixed text, because
 * a query can only bind 999 values on Android 11 and a library can have more folders. The check
 * for an empty table runs once per query and keeps the usual case, no excluded songs, from reading
 * the folder of every row.
 */
internal const val IN_INCLUDED_FOLDER =
    "(NOT EXISTS (SELECT 1 FROM excluded_folders) " +
        "OR songs.parent_directory_path NOT IN (SELECT path FROM excluded_folders))"
