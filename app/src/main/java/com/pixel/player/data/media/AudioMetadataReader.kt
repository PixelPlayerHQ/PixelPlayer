package com.pixel.player.data.media

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.annotation.VisibleForTesting
import com.kyant.taglib.TagLib
import com.pixel.player.data.diagnostics.PerformanceMetrics
import com.pixel.player.utils.EmbeddedLyricsInspector
import com.pixel.player.utils.GenreParser
import com.pixel.player.utils.repairUtf8Mojibake
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.id3.AbstractID3v2Tag
import org.jaudiotagger.tag.mp4.Mp4Tag
import org.jaudiotagger.tag.reference.PictureTypes
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTag
import org.jaudiotagger.tag.wav.WavTag
import timber.log.Timber
import java.io.File

data class AudioMetadata(
    val title: String?,
    val artist: String?,
    /** Every physical ARTIST field, in tag order. [artist] remains the primary value. */
    val artists: List<String>,
    val albumArtist: String?,
    val album: String?,
    val genre: String?,
    val composer: String?,
    val lyrics: String?,
    val durationMs: Long?,
    val trackNumber: Int?,
    val discNumber: Int?,
    val year: Int?,
    val bitrate: Int?,
    val sampleRate: Int?,
    val artwork: AudioMetadataArtwork?,
    val replayGainTrackGainDb: Float? = null,
    val replayGainAlbumGainDb: Float? = null,
    val rating: Int? = null,
    val customFields: List<CustomMetadataField> = emptyList(),
    val mbRecordingId: String? = null,
    val mbReleaseId: String? = null,
    val mbArtistId: String? = null
)

private val MBID_REGEX =
    Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", RegexOption.IGNORE_CASE)

/**
 * Returns the first well-formed MusicBrainz identifier among tag values. Some taggers join
 * multiple artist IDs into one value ("id1; id2" or "id1/id2"), so each value is split first.
 * Malformed IDs are dropped because ListenBrainz rejects listens carrying an invalid MBID.
 */
internal fun firstMusicBrainzId(values: Iterable<String?>?): String? =
    values?.asSequence().orEmpty()
        .filterNotNull()
        .flatMap { it.split(';', '/', ',').asSequence() }
        .map { it.trim() }
        .firstOrNull { MBID_REGEX.matches(it) }
        ?.lowercase()

/**
 * Normalizes values read from repeated metadata fields without changing their source order.
 *
 * Vorbis comments and some ID3 writers can store ARTIST more than once. Keeping this helper
 * format-agnostic lets both TagLib's property map and JAudioTagger's field list use the exact
 * same case-insensitive de-duplication policy.
 */
internal fun normalizeArtistMetadataValues(
    vararg sources: Iterable<String>?
): List<String> {
    val result = mutableListOf<String>()
    sources.forEach { source ->
        source?.forEach { value ->
            val normalized = value.trim()
            if (normalized.isNotEmpty() && result.none { it.equals(normalized, ignoreCase = true) }) {
                result += normalized
            }
        }
    }
    return result
}

data class AudioMetadataArtwork(
    val bytes: ByteArray,
    val mimeType: String?
)

object AudioMetadataReader {

    private const val TAG = "AudioMetadataReader"

    /** Formats that store a type (front cover, booklet page, artist...) with every picture. */
    private val EXTENSIONS_WITH_PICTURE_TYPES = setOf("flac", "ogg", "oga", "opus", "mp3")
    private val DB_SUFFIX_REGEX = Regex("(?i)db")

    /**
     * Per-file diagnostic logging (TagLib property maps, parsed fields, fallback hits) runs on
     * the library-scan hot path, and each line interpolates the file name and, in one case, the
     * whole TagLib property-key set. The templates are built before Timber checks whether the
     * line is loggable, so it is gated off entirely. Flip to true only when actively diagnosing
     * tag parsing.
     */
    private const val VERBOSE_LOGGING = false

    fun readSourceUrl(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { fd ->
                TagLib.getMetadata(fd.detachFd(), readPictures = false)
                    ?.propertyMap
                    ?.let(::findEmbeddedSourceUrl)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun read(context: Context, uri: Uri): AudioMetadata? {
        val tempFile = createTempAudioFileFromUri(context, uri) ?: run {
            Timber.tag(TAG).w("Unable to create temp file for uri: $uri")
            return null
        }

        return try {
            read(tempFile)
        } finally {
            try {
                tempFile.delete()
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Failed to delete temp file")
            }
        }
    }

    fun read(
        file: File,
        readArtwork: Boolean = true,
        readCustomMetadata: Boolean = false,
        readAudioProperties: Boolean = true
    ): AudioMetadata? {
        val startNanos = System.nanoTime()
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                val audioProperties = if (readAudioProperties) {
                    TagLib.getAudioProperties(fd.dup().detachFd())
                } else {
                    null
                }
                val durationMs = audioProperties?.length?.takeIf { it > 0 }?.let { it * 1000L }
                val bitrate = audioProperties?.bitrate?.takeIf { it > 0 }?.let { it * 1000 }
                val sampleRate = audioProperties?.sampleRate?.takeIf { it > 0 }

                val metadata = TagLib.getMetadata(fd.dup().detachFd(), readPictures = false)
                val propertyMap = metadata?.propertyMap ?: emptyMap()

                if (VERBOSE_LOGGING) {
                    Timber.tag(TAG).d("TagLib propertyMap keys for ${file.name}: ${propertyMap.keys}")
                }

                val title = propertyMap["TITLE"]?.firstOrNull()?.takeIf { it.isNotBlank() }
                val artists = normalizeArtistMetadataValues(propertyMap["ARTIST"]?.asIterable())
                val artist = artists.firstOrNull()
                val albumArtist = propertyMap["ALBUMARTIST"]?.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: propertyMap["ALBUM ARTIST"]?.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: propertyMap["BAND"]?.firstOrNull()?.takeIf { it.isNotBlank() }
                val album = propertyMap["ALBUM"]?.firstOrNull()?.takeIf { it.isNotBlank() }
                // GENRE is multi-valued (ID3v2.4 lists, repeated Vorbis fields); keep every value.
                val genre = GenreParser.joinValues(propertyMap["GENRE"]?.asIterable() ?: emptyList())
                val composer = propertyMap["COMPOSER"]?.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: propertyMap["TCOM"]?.firstOrNull()?.takeIf { it.isNotBlank() }
                // Same key matching the lyrics loader uses, so a tag the scan stores is a tag
                // the loader can read back (LYRICS:ENG, UNSYNCEDLYRICS, multi-value fields...).
                val lyrics = EmbeddedLyricsInspector.pickRawField(propertyMap)
                val trackString = propertyMap["TRACKNUMBER"]?.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: propertyMap["TRACK"]?.firstOrNull()?.takeIf { it.isNotBlank() }
                val trackNumber = trackString?.substringBefore('/')?.toIntOrNull()
                val discString = propertyMap["DISCNUMBER"]?.firstOrNull()?.takeIf { it.isNotBlank() }
                    ?: propertyMap["DISC"]?.firstOrNull()?.takeIf { it.isNotBlank() }
                val discNumber = discString?.substringBefore('/')?.toIntOrNull()
                val year = propertyMap["DATE"]?.firstOrNull()?.takeIf { it.isNotBlank() }?.take(4)?.toIntOrNull()
                    ?: propertyMap["YEAR"]?.firstOrNull()?.takeIf { it.isNotBlank() }?.toIntOrNull()
                val replayGainTrackGainDb = extractReplayGainDb(
                    propertyMap = propertyMap,
                    keys = listOf("REPLAYGAIN_TRACK_GAIN", "REPLAYGAIN_TRACK_GAIN_DB", "R128_TRACK_GAIN")
                )
                val replayGainAlbumGainDb = extractReplayGainDb(
                    propertyMap = propertyMap,
                    keys = listOf("REPLAYGAIN_ALBUM_GAIN", "REPLAYGAIN_ALBUM_GAIN_DB", "R128_ALBUM_GAIN")
                )
                // TagLib maps ID3 UFID/TXXX, MP4 freeform atoms and Vorbis comments to these keys.
                val mbRecordingId = firstMusicBrainzId(propertyMap["MUSICBRAINZ_TRACKID"]?.asIterable())
                val mbReleaseId = firstMusicBrainzId(propertyMap["MUSICBRAINZ_ALBUMID"]?.asIterable())
                val mbArtistId = firstMusicBrainzId(propertyMap["MUSICBRAINZ_ARTISTID"]?.asIterable())
                val tagFamily = metadataTagFamily(file.extension)
                val propertyMapRating = if (readCustomMetadata) {
                    listOf("RATING", "POPULARIMETER")
                        .firstNotNullOfOrNull { key -> propertyMap[key]?.firstOrNull() }
                        ?.let { decodeRatingFromTag(it, tagFamily) }
                } else {
                    null
                }
                val customFields = if (readCustomMetadata) {
                    extractEditableCustomMetadataFields(propertyMap)
                } else {
                    emptyList()
                }

                if (VERBOSE_LOGGING) {
                    Timber.tag(TAG).d("TagLib result for ${file.name}: title=$title, artist=$artist, album=$album, genre=$genre")
                }

                val artwork = if (readArtwork) readFrontCover(fd) else null

                // Custom metadata always goes through JAudioTagger, but only a TagLib gap counts as
                // a fallback in the performance report.
                val tagLibIncomplete = title == null || artist == null || (readArtwork && artwork == null)
                val fallback = if (tagLibIncomplete || readCustomMetadata) {
                    if (tagLibIncomplete) {
                        if (VERBOSE_LOGGING) {
                            Timber.tag(TAG).d("TagLib incomplete for ${file.name}, trying JAudioTagger fallback...")
                        }
                        PerformanceMetrics.increment(PerformanceMetrics.Counters.METADATA_FALLBACK_JAUDIOTAGGER)
                    }
                    readWithJAudioTagger(
                        file,
                        readArtwork = readArtwork,
                        readCustomMetadata = readCustomMetadata
                    )
                } else null

                val resolvedArtists = artists.ifEmpty { fallback?.artists.orEmpty() }
                    .mapNotNull(::repaired)

                AudioMetadata(
                    title = repaired(title ?: fallback?.title),
                    artist = resolvedArtists.firstOrNull() ?: artist ?: fallback?.artist,
                    artists = resolvedArtists,
                    albumArtist = repaired(albumArtist ?: fallback?.albumArtist),
                    album = repaired(album ?: fallback?.album),
                    genre = repaired(genre ?: fallback?.genre),
                    composer = repaired(composer ?: fallback?.composer),
                    lyrics = lyrics ?: fallback?.lyrics,
                    durationMs = durationMs ?: fallback?.durationMs,
                    trackNumber = trackNumber ?: fallback?.trackNumber,
                    discNumber = discNumber ?: fallback?.discNumber,
                    year = year ?: fallback?.year,
                    bitrate = bitrate ?: fallback?.bitrate,
                    sampleRate = sampleRate ?: fallback?.sampleRate,
                    artwork = artwork ?: fallback?.artwork,
                    replayGainTrackGainDb = replayGainTrackGainDb ?: fallback?.replayGainTrackGainDb,
                    replayGainAlbumGainDb = replayGainAlbumGainDb ?: fallback?.replayGainAlbumGainDb,
                    rating = fallback?.rating ?: propertyMapRating,
                    customFields = customFields.ifEmpty { fallback?.customFields.orEmpty() },
                    mbRecordingId = mbRecordingId ?: fallback?.mbRecordingId,
                    mbReleaseId = mbReleaseId ?: fallback?.mbReleaseId,
                    mbArtistId = mbArtistId ?: fallback?.mbArtistId
                )
            }
        } catch (error: Exception) {
            Timber.tag(TAG).e(error, "Unable to read metadata from file: ${file.absolutePath}")
            null
        } finally {
            PerformanceMetrics.recordTiming(
                PerformanceMetrics.Timings.METADATA_READ,
                (System.nanoTime() - startNanos) / 1_000_000
            )
        }
    }

    /** Old MP3 tags often hold UTF-8 text marked as Latin-1; MediaStore's text gets the same repair. */
    private fun repaired(text: String?): String? = text?.let { repairUtf8Mojibake(it) ?: it }

    /**
     * The front cover embedded in [file], or its first picture when none is marked as the front
     * cover. Null when there is no picture, and for formats that don't tell pictures apart.
     */
    fun readFrontCover(file: File): AudioMetadataArtwork? {
        if (file.extension.lowercase() !in EXTENSIONS_WITH_PICTURE_TYPES) return null
        return try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                readFrontCover(fd)
            }
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Unable to read pictures from file: ${file.name}")
            null
        }
    }

    /** Takes over the descriptor in [fd]. */
    private fun readFrontCover(fd: ParcelFileDescriptor): AudioMetadataArtwork? {
        val picture = TagLib.getFrontCover(fd.detachFd()) ?: return null
        val data = picture.data.takeIf { it.isNotEmpty() && isValidImageData(it) } ?: return null
        return AudioMetadataArtwork(
            bytes = data,
            mimeType = picture.mimeType.takeIf { it.isNotBlank() } ?: guessImageMimeType(data)
        )
    }

    /**
     * Reads only the lyrics-bearing tag fields of [file].
     *
     * Returns null when no reader could open the tag at all, which callers must not confuse with
     * an empty map (the tag was read fine and holds no lyrics). TagLib is tried first;
     * JAudioTagger only gets a turn when TagLib could not read the file, so files that simply
     * have no lyrics never pay for the slower reader.
     */
    fun readLyricsFields(file: File): Map<String, Array<String>>? {
        if (!file.isFile || !file.canRead()) return null

        val viaTagLib = try {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                TagLib.getMetadata(fd.detachFd(), readPictures = false)?.propertyMap
            }
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "TagLib could not read lyrics fields: ${file.name}")
            null
        }
        if (viaTagLib != null) {
            return viaTagLib.filterKeys { EmbeddedLyricsInspector.isLyricsKey(it) }
        }

        return try {
            java.util.logging.Logger.getLogger("org.jaudiotagger").level = java.util.logging.Level.OFF
            val tag = AudioFileIO.read(file).tag ?: return emptyMap()
            val values = tag.getAll(FieldKey.LYRICS).filter { it.isNotBlank() }
            if (values.isEmpty()) emptyMap() else mapOf("LYRICS" to values.toTypedArray())
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "JAudioTagger could not read lyrics fields: ${file.name}")
            null
        }
    }

    /**
     * Fallback reader using JAudioTagger for files where TagLib can't map ID3 frames.
     * Called when TagLib leaves key metadata or requested artwork unresolved, or when custom
     * metadata is requested. Artwork is decoded only when [readArtwork] is set, so library scans
     * do not allocate multi-megabyte covers for poorly tagged files.
     */
    @VisibleForTesting
    internal fun readWithJAudioTagger(
        file: File,
        readArtwork: Boolean,
        readCustomMetadata: Boolean = false
    ): AudioMetadata? {
        return try {
            java.util.logging.Logger.getLogger("org.jaudiotagger").level = java.util.logging.Level.OFF

            val audioFile = AudioFileIO.read(file)
            val tag = audioFile.tag
            val header = audioFile.audioHeader

            if (VERBOSE_LOGGING) {
                Timber.tag(TAG).d("JAudioTagger: tag class=${tag?.javaClass?.simpleName}, " +
                        "header=${header?.format}, sampleRate=${header?.sampleRateAsNumber}")
            }

            val title = tag?.getFirst(FieldKey.TITLE)?.takeIf { it.isNotBlank() }
            val artists = normalizeArtistMetadataValues(
                runCatching { tag?.getAll(FieldKey.ARTIST) }.getOrNull(),
                listOfNotNull(
                    runCatching { tag?.getFirst(FieldKey.ARTIST) }
                        .getOrNull()
                        ?.takeIf { it.isNotBlank() }
                )
            )
            val artist = artists.firstOrNull()
            val albumArtist = tag?.getFirst(FieldKey.ALBUM_ARTIST)?.takeIf { it.isNotBlank() }
            val album = tag?.getFirst(FieldKey.ALBUM)?.takeIf { it.isNotBlank() }
            val genreValues = runCatching { tag?.getAll(FieldKey.GENRE) }.getOrNull().orEmpty()
            // getFirst resolves ID3v1 numeric genres such as "(17)", so it reads a single value.
            val genre = if (genreValues.size > 1) {
                GenreParser.joinValues(genreValues)
            } else {
                tag?.getFirst(FieldKey.GENRE)?.takeIf { it.isNotBlank() }
            }
            val composer = tag?.getFirst(FieldKey.COMPOSER)?.takeIf { it.isNotBlank() }
            val lyrics = runCatching { tag?.getAll(FieldKey.LYRICS) }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?.let { EmbeddedLyricsInspector.pickRawField(mapOf("LYRICS" to it.toTypedArray())) }
            val trackNumber = tag?.getFirst(FieldKey.TRACK)?.takeIf { it.isNotBlank() }
                ?.substringBefore('/')?.toIntOrNull()
            val discNumber = tag?.getFirst(FieldKey.DISC_NO)?.takeIf { it.isNotBlank() }
                ?.substringBefore('/')?.toIntOrNull()
            val year = tag?.getFirst(FieldKey.YEAR)?.takeIf { it.isNotBlank() }
                ?.take(4)?.toIntOrNull()
            val rating = if (readCustomMetadata) {
                val actualTagFamily = when (tag) {
                    is AbstractID3v2Tag, is WavTag -> MetadataTagFamily.ID3
                    is FlacTag, is VorbisCommentTag -> MetadataTagFamily.VORBIS
                    is Mp4Tag -> MetadataTagFamily.MP4
                    else -> metadataTagFamily(file.extension)
                }
                runCatching { tag?.getFirst(FieldKey.RATING) }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { decodeRatingFromTag(it, actualTagFamily) }
            } else {
                null
            }

            fun mbid(key: FieldKey) = firstMusicBrainzId(runCatching { tag?.getAll(key) }.getOrNull())

            val durationMs = header?.trackLength?.takeIf { it > 0 }?.let { it * 1000L }
            val bitrate = header?.bitRateAsNumber?.takeIf { it > 0 }?.toInt()?.let { it * 1000 }
            val sampleRate = header?.sampleRateAsNumber?.takeIf { it > 0 }

            val artwork = if (readArtwork) {
                val frontCover = tag?.artworkList?.firstOrNull { it.pictureType == PictureTypes.DEFAULT_ID }
                (frontCover ?: tag?.firstArtwork)?.let { art ->
                    art.binaryData?.takeIf { it.isNotEmpty() && isValidImageData(it) }?.let { data ->
                        AudioMetadataArtwork(
                            bytes = data,
                            mimeType = art.mimeType?.takeIf { it.isNotBlank() } ?: guessImageMimeType(data)
                        )
                    }
                }
            } else {
                null
            }

            if (VERBOSE_LOGGING) {
                Timber.tag(TAG).d("JAudioTagger result for ${file.name}: title=$title, artist=$artist, " +
                        "album=$album, genre=$genre, artwork=${artwork != null}")
            }

            AudioMetadata(
                title = title,
                artist = artist,
                artists = artists,
                albumArtist = albumArtist,
                album = album,
                genre = genre,
                composer = composer,
                lyrics = lyrics,
                durationMs = durationMs,
                trackNumber = trackNumber,
                discNumber = discNumber,
                year = year,
                bitrate = bitrate,
                sampleRate = sampleRate,
                artwork = artwork,
                rating = rating,
                mbRecordingId = mbid(FieldKey.MUSICBRAINZ_TRACK_ID),
                mbReleaseId = mbid(FieldKey.MUSICBRAINZ_RELEASEID),
                mbArtistId = mbid(FieldKey.MUSICBRAINZ_ARTISTID)
            )
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "JAudioTagger fallback FAILED for: ${file.name}")
            null
        }
    }

    private fun extractReplayGainDb(
        propertyMap: Map<String, Array<String>>,
        keys: List<String>
    ): Float? {
        for (key in keys) {
            val rawValue = propertyMap[key]?.firstOrNull() ?: continue
            val parsedValue = parseReplayGainDb(rawValue)
            if (parsedValue != null) {
                return parsedValue
            }
        }
        return null
    }

    private fun parseReplayGainDb(rawValue: String?): Float? {
        val cleanedValue = rawValue
            ?.trim()
            ?.replace(',', '.')
            ?.replace(DB_SUFFIX_REGEX, "")
            ?.trim()
            ?: return null
        return cleanedValue.toFloatOrNull()
    }
}
