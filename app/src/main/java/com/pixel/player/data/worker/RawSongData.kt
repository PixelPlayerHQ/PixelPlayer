package com.pixel.player.data.worker

import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.SourceType
import com.pixel.player.utils.repairUtf8Mojibake
import java.util.concurrent.TimeUnit

/** Raw data extracted from a MediaStore cursor row - lightweight class for fast iteration */
internal data class RawSongData(
    val id: Long,
    val albumId: Long,
    val artistId: Long,
    val filePath: String,
    val parentDir: String,
    val mimeType: String?,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String?,
    val duration: Long,
    val trackNumber: Int,
    val discNumber: Int?,
    val year: Int,
    val dateAdded: Long,
    val dateModified: Long,
    val genre: String?,
    /** Start of a CUE track inside the image at [filePath]; null for ordinary files. */
    val cueStartMs: Long? = null,
    /** End of a CUE track inside the image at [filePath]; null for ordinary files. */
    val cueEndMs: Long? = null,
    /** The MediaStore id of the image file a CUE track plays from. */
    val cueImageId: Long? = null
)

/**
 * The order a scan reads files in: the songs of an album stay together, and an interrupted scan
 * can tell which files it had already stored.
 */
internal val SCAN_ORDER: Comparator<RawSongData> = compareBy<RawSongData>({ it.albumId }, { it.id })

private const val SCAN_BATCH_SIZE = 1_000

/**
 * Splits [songs], sorted in [SCAN_ORDER], into the parts a scan stores one after another. A part
 * ends with an album once it has [batchSize] songs, and at twice that size in any case.
 */
internal fun scanBatches(songs: List<RawSongData>, batchSize: Int = SCAN_BATCH_SIZE): List<List<RawSongData>> {
    val batches = ArrayList<List<RawSongData>>()
    var start = 0
    for (end in 1..songs.size) {
        val size = end - start
        val endsAlbum = end == songs.size || songs[end].albumId != songs[end - 1].albumId
        if (end == songs.size || (size >= batchSize && endsAlbum) || size >= 2 * batchSize) {
            batches += songs.subList(start, end)
            start = end
        }
    }
    return batches
}

/**
 * The song row for this file with MediaStore's values only. The scan then overrides the
 * descriptive fields with the file's embedded tags, and replaces the artist and album ids with the
 * app's own, so only the remaining fields can be compared with MediaStore later: see
 * [isSongUnchanged].
 */
internal fun RawSongData.toSongEntity(
    contentUriString: String,
    albumArtUriString: String?
): SongEntity = SongEntity(
    id = id,
    title = title,
    artistName = artist,
    artistId = artistId,
    albumArtist = albumArtist,
    albumName = album,
    albumId = albumId,
    contentUriString = contentUriString,
    albumArtUriString = albumArtUriString,
    duration = duration,
    genre = genre,
    filePath = filePath,
    parentDirectoryPath = parentDir,
    trackNumber = trackNumber,
    discNumber = discNumber,
    year = year,
    dateAdded = when {
        dateAdded >= 100_000_000_000_000L -> dateAdded / 1_000L
        dateAdded >= 100_000_000_000L -> dateAdded
        dateAdded > 0L -> TimeUnit.SECONDS.toMillis(dateAdded)
        else -> System.currentTimeMillis()
    },
    mimeType = mimeType,
    sourceType = SourceType.LOCAL,
    mediaStoreDateAdded = dateAdded,
    mediaStoreDateModified = dateModified,
    cueStartMs = cueStartMs,
    cueEndMs = cueEndMs
)

/**
 * Whether [stored] was indexed from the file as MediaStore describes it now, so its tags don't
 * have to be read again.
 *
 * Compares only values that are stored exactly as MediaStore reports them. Titles, artists,
 * albums, track numbers and years come from the embedded tags or the user, and artist and album
 * ids are the app's own, so all of those differ from [raw] for files that never changed. A row
 * without stored MediaStore dates doesn't match and is processed once, which fills them in.
 */
internal fun isSongUnchanged(
    raw: RawSongData,
    stored: SongEntity?,
    metadataCharsetRepairPending: Boolean
): Boolean = stored != null &&
    stored.filePath == raw.filePath &&
    stored.duration == raw.duration &&
    stored.mediaStoreDateAdded == raw.dateAdded &&
    stored.mediaStoreDateModified == raw.dateModified &&
    !(metadataCharsetRepairPending && mayHaveDamagedText(raw, stored))

/**
 * The one-time charset repair looks for text an older version damaged in files that didn't change.
 * Text that merely comes from the embedded tags matches too, which costs one extra read. Album
 * artist and genre have nothing to be compared with, so they are looked at by themselves.
 */
private fun mayHaveDamagedText(raw: RawSongData, stored: SongEntity): Boolean =
    (!stored.titleUserEdited && stored.title != raw.title) ||
        (!stored.artistUserEdited && stored.artistName != raw.artist) ||
        (!stored.albumUserEdited && stored.albumName != raw.album) ||
        isDamagedText(stored.albumArtist) ||
        (!stored.genreUserEdited && isDamagedText(stored.genre))

/** Whether [text] lost characters, or is UTF-8 that was read as Latin-1. */
private fun isDamagedText(text: String?): Boolean =
    text != null && ('\uFFFD' in text || repairUtf8Mojibake(text) != null)
