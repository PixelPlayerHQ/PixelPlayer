package com.pixel.player.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface AlbumArtThemeDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTheme(theme: AlbumArtThemeEntity)

    @Query(
        "SELECT * FROM album_art_themes WHERE albumArtUriString = :uriString AND paletteStyle = :paletteStyle"
    )
    suspend fun getThemeByUriAndStyle(uriString: String, paletteStyle: String): AlbumArtThemeEntity?

    @Query("DELETE FROM album_art_themes WHERE albumArtUriString IN (:uriStrings)")
    suspend fun deleteThemesByUris(uriStrings: List<String>)

    @Query("""
        DELETE FROM album_art_themes
        WHERE albumArtUriString GLOB 'pixelplayer_local_art://*'
           OR albumArtUriString GLOB 'pixelplay_local_art://*'
    """)
    suspend fun deleteLocalArtworkThemes()

    /**
     * Deletes the themes that no song, album or artist uses any more, and those whose style does
     * not end in [algorithmVersion].
     */
    @Query("""
        DELETE FROM album_art_themes
        WHERE paletteStyle NOT GLOB '*|' || :algorithmVersion
           OR albumArtUriString NOT IN (
                SELECT album_art_uri_string FROM songs WHERE album_art_uri_string IS NOT NULL
                UNION
                SELECT album_art_uri_string FROM albums WHERE album_art_uri_string IS NOT NULL
                UNION
                SELECT image_url FROM artists WHERE image_url IS NOT NULL
                UNION
                SELECT custom_image_uri FROM artists WHERE custom_image_uri IS NOT NULL
           )
    """)
    suspend fun deleteUnusedThemes(algorithmVersion: String)
}
