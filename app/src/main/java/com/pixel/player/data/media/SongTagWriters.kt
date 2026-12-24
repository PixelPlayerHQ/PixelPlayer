package com.pixel.player.data.media

import android.graphics.BitmapFactory
import android.os.ParcelFileDescriptor
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.audio.flac.metadatablock.MetadataBlockDataPicture
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.Tag
import org.jaudiotagger.tag.TagField
import org.jaudiotagger.tag.TagTextField
import org.jaudiotagger.tag.aiff.AiffTag
import org.jaudiotagger.tag.flac.FlacTag
import org.jaudiotagger.tag.id3.AbstractID3v2Frame
import org.jaudiotagger.tag.id3.AbstractID3v2Tag
import org.jaudiotagger.tag.id3.ID3v22Tag
import org.jaudiotagger.tag.id3.framebody.FrameBodyAPIC
import org.jaudiotagger.tag.id3.framebody.FrameBodyTXXX
import org.jaudiotagger.tag.images.AndroidArtwork
import org.jaudiotagger.tag.mp4.Mp4Tag
import org.jaudiotagger.tag.mp4.field.Mp4TagReverseDnsField
import org.jaudiotagger.tag.vorbiscomment.VorbisCommentTag
import org.jaudiotagger.tag.wav.WavTag
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Locale
import java.util.logging.Level
import java.util.logging.Logger

private const val TAG = "SongTagWriters"

/**
 * Writes [song] with [changes] applied to its tags to [copy], and makes sure the copy still holds
 * exactly the audio of [song]. When the first writer for the [container] fails, the next one
 * starts over from the untouched song. Nothing is written to [song]; if this throws, [copy] is
 * incomplete and must not be used. [changes] must be [SongTagChanges.validated].
 */
@Throws(IOException::class)
internal fun writeEditedCopy(song: File, copy: File, container: AudioContainer, changes: SongTagChanges) {
    var failure: Exception? = null
    for (writer in writersFor(container)) {
        try {
            writer(song, copy, container, changes)
            if (holdsSameAudio(song, copy, container)) return
            failure = IOException("The audio changed while its $container tags were written")
        } catch (e: UnsupportedOggException) {
            throw e
        } catch (e: Exception) {
            failure = e
        }
        Timber.tag(TAG).w(failure, "Could not edit the tags of ${song.name}")
    }
    throw IOException("The $container tags could not be written", failure)
}

private typealias TagWriter = (song: File, copy: File, container: AudioContainer, changes: SongTagChanges) -> Unit

private fun writersFor(container: AudioContainer): List<TagWriter> = when (container) {
    AudioContainer.OGG_OPUS, AudioContainer.OGG_VORBIS -> listOf(::writeWithOggComments)
    // TagLib's Android binding drops the size of FLAC pictures, so it only steps in on failure.
    AudioContainer.FLAC -> listOf(::writeWithJAudioTagger, ::writeWithTagLib)
    AudioContainer.OGG_OTHER -> emptyList()
    else -> listOf(::writeWithTagLib, ::writeWithJAudioTagger)
}

private fun writeWithOggComments(song: File, copy: File, container: AudioContainer, changes: SongTagChanges) {
    rewriteOggComments(song, copy) { comments ->
        comments.applyText(changes)
        comments.applyRating(changes.customMetadata.rating, MetadataTagFamily.VORBIS)
        changes.coverArt?.let { cover ->
            val (width, height) = cover.imageSize()
            comments.setCover(cover.newImage, cover.mimeType, width, height)
        }
    }
}

/** Writes the rating as an ordinary field, which is where Vorbis comments keep it. */
private fun TagFields.applyRating(rating: MetadataValueUpdate<Int>, family: MetadataTagFamily) {
    when (rating) {
        MetadataValueUpdate.Keep -> Unit
        MetadataValueUpdate.Clear -> this[RATING] = emptyList()
        is MetadataValueUpdate.Set -> this[RATING] = listOf(encodeRatingForTag(rating.value, family))
    }
}

private const val RATING = "RATING"

/** The picture to embed, or null to remove the pictures. */
private val CoverArtUpdate.newImage: ByteArray?
    get() = if (isDeletion) null else requireNotNull(bytes) { "A new cover without an image" }

private fun CoverArtUpdate.imageSize(): Pair<Int, Int> {
    val image = newImage ?: return 0 to 0
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(image, 0, image.size, options)
    return options.outWidth.coerceAtLeast(0) to options.outHeight.coerceAtLeast(0)
}

// TagLib

private fun writeWithTagLib(song: File, copy: File, container: AudioContainer, changes: SongTagChanges) {
    song.copyTo(copy, overwrite = true)
    val properties = readWithTagLib(copy)
    val edited = PropertyMapFields(LinkedHashMap(properties))
    edited.applyText(changes)
    val hasOrdinaryRating = container.tagFamily == MetadataTagFamily.VORBIS ||
        (container == AudioContainer.MP4 && RandomAccessFile(copy, "r").use { it.isFragmentedWithoutRating() })
    if (hasOrdinaryRating) edited.applyRating(changes.customMetadata.rating, container.tagFamily)
    if (container == AudioContainer.MP4) keepLetterCaseOfMp4Fields(copy, properties, edited)

    ParcelFileDescriptor.open(copy, ParcelFileDescriptor.MODE_READ_WRITE).use { fd ->
        if (!TagLib.savePropertyMap(fd.duplicateAtStart(), HashMap(edited.properties))) {
            throw IOException("TagLib could not save the text fields")
        }
        changes.coverArt?.let { cover ->
            val pictures = cover.newImage?.let { image ->
                val current = TagLib.getPictures(fd.duplicateAtStart()).filterNotNull().map { it.withAsciiDescription() }
                withFrontCover(current, Picture(image, COVER_DESCRIPTION, TAGLIB_FRONT_COVER, cover.mimeType)) {
                    it.typeNumber()
                }
            }.orEmpty()
            if (!TagLib.savePictures(fd.duplicateAtStart(), pictures.toTypedArray())) {
                throw IOException("TagLib could not save the cover")
            }
        }
    }
    if (changes.customMetadata.fields.isNotEmpty()) {
        // TagLib skips a name that a format has no place for, without saying so.
        val saved = readWithTagLib(copy)
        changes.customMetadata.fields.forEach { field ->
            val before = properties[field.key]?.toList().orEmpty()
            val after = saved[field.key]?.toList().orEmpty()
            val wanted = listOfNotNull(field.value)
            if (after.isEmpty() != wanted.isEmpty() || (after == before && before != wanted)) {
                throw IOException("TagLib did not save the field ${field.key}")
            }
        }
    }
    // TagLib has no name for the ID3 and MP4 rating fields that players read.
    if (!hasOrdinaryRating) {
        editWithJAudioTagger(copy, SongTagChanges(customMetadata = changes.customMetadata.ratingOnly()))
    }
}

private fun readWithTagLib(file: File): Map<String, Array<String>> =
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
        TagLib.getMetadata(fd.dup().detachFd(), readPictures = false)?.propertyMap
    } ?: throw IOException("TagLib cannot read ${file.name}")

private fun CustomMetadataChanges.ratingOnly() = CustomMetadataChanges(rating = rating)

private const val TAGLIB_FRONT_COVER = "Front Cover"

private fun Picture.typeNumber(): Int? = when (pictureType) {
    "" -> null
    "Other" -> PICTURE_TYPE_OTHER
    TAGLIB_FRONT_COVER -> PICTURE_TYPE_FRONT_COVER
    else -> -1
}

/** The binding garbles other characters in descriptions it saves. */
private fun Picture.withAsciiDescription(): Picture =
    if (description.all { it.code in 0x20..0x7E }) this else copy(description = "")

/** The property map TagLib reads and writes. */
internal class PropertyMapFields(val properties: MutableMap<String, Array<String>>) : TagFields {
    override val names: Collection<String> get() = properties.keys.toList()

    override fun get(name: String): List<String> =
        properties.entries.filter { it.key.equals(name, ignoreCase = true) }.flatMap { it.value.asIterable() }

    override fun set(name: String, values: List<String>) {
        properties.keys.removeAll { it.equals(name, ignoreCase = true) }
        if (values.isNotEmpty()) properties[name] = values.toTypedArray()
    }
}

/**
 * TagLib reports iTunes fields such as "iTunSMPB" (which holds the gapless playback data) in upper
 * case and saves them under that name, next to the one in the file. This keeps the untouched ones
 * out of the [edited] map, which leaves them alone, and renames those that [edited] changes, so
 * that TagLib replaces them.
 */
private fun keepLetterCaseOfMp4Fields(copy: File, original: Map<String, Array<String>>, edited: PropertyMapFields) {
    RandomAccessFile(copy, "rw").use { file ->
        val fields = file.itunesFields()
        fields.filter { it.name != it.key }.groupBy { it.key }.forEach { (key, mixedCase) ->
            val before = original[key] ?: return@forEach
            if (!before.contentEquals(edited.properties[key])) {
                mixedCase.forEach { field ->
                    file.seek(field.namePosition)
                    file.write(key.toByteArray(Charsets.US_ASCII))
                }
            } else {
                // Values of the field in upper case come first, those of its other spellings last.
                edited[key] = if (fields.any { it.name == key }) before.dropLast(mixedCase.size) else emptyList()
            }
        }
    }
}

private class ItunesField(val name: String, val namePosition: Long) {
    val key: String = name.uppercase(Locale.ROOT)
}

private fun RandomAccessFile.childrenOf(box: Mp4Box, skip: Int = 0): List<Mp4Box> =
    mp4Boxes(box.contentStart + skip, box.contentStart + box.contentLength).orEmpty()

private fun List<Mp4Box>.child(type: String): Mp4Box? = firstOrNull { it.type == type }

/** The tag fields of an MP4 file. */
private fun RandomAccessFile.mp4TagFields(): List<Mp4Box> {
    val meta = mp4TopLevelBoxes().child("moov")
        ?.let { childrenOf(it).child("udta") }
        ?.let { childrenOf(it).child("meta") }
        ?: return emptyList()
    // QuickTime writes this box without the version and flags that MP4 puts first.
    val list = childrenOf(meta, skip = 4).child("ilst") ?: childrenOf(meta).child("ilst")
    return list?.let { childrenOf(it) }.orEmpty()
}

/**
 * JAudioTagger, which writes the "rate" field, cannot edit a fragmented MP4. As long as there is
 * no such field, which readers would prefer, the rating can go into one that TagLib writes.
 */
private fun RandomAccessFile.isFragmentedWithoutRating(): Boolean =
    mp4TopLevelBoxes().any { it.type == "moof" } && mp4TagFields().none { it.type == "rate" }

/** The fields an MP4 file stores under "----:com.apple.iTunes:" names. */
private fun RandomAccessFile.itunesFields(): List<ItunesField> =
    mp4TagFields().filter { it.type == "----" }.mapNotNull { field ->
        val parts = childrenOf(field)
        fun text(type: String): Pair<Long, String>? = parts.child(type)?.takeIf { it.contentLength in 5..1024 }?.let { box ->
            val bytes = ByteArray(box.contentLength.toInt() - 4)
            readAt(box.contentStart + 4, bytes)
            box.contentStart + 4 to String(bytes, Charsets.ISO_8859_1)
        }
        val (position, name) = text("name") ?: return@mapNotNull null
        ItunesField(name, position).takeIf {
            text("mean")?.second == MP4_ITUNES_MEAN && name.all { char -> char.code in 0x20..0x7E }
        }
    }

private const val MP4_ITUNES_MEAN = "com.apple.iTunes"

// JAudioTagger

private fun writeWithJAudioTagger(song: File, copy: File, container: AudioContainer, changes: SongTagChanges) {
    song.copyTo(copy, overwrite = true)
    editWithJAudioTagger(copy, changes)
}

private fun editWithJAudioTagger(file: File, changes: SongTagChanges) {
    if (changes.isEmpty) return
    Logger.getLogger("org.jaudiotagger").level = Level.OFF
    val audioFile = AudioFileIO.read(file)
    when (val tag = audioFile.tagOrCreateAndSetDefault) {
        is FlacTag -> {
            val comments = VorbisCommentTagFields(tag.vorbisCommentTag)
            comments.applyText(changes)
            comments.applyRating(changes.customMetadata.rating, MetadataTagFamily.VORBIS)
            changes.coverArt?.let { tag.applyCover(it) }
        }
        is Mp4Tag -> {
            Mp4TagFields(tag).applyText(changes)
            tag.applyNativeRating(changes.customMetadata.rating, MetadataTagFamily.MP4)
            changes.coverArt?.let { cover ->
                val pictures = tag.withCover(cover, tag.getFields(FieldKey.COVER_ART)) { null }
                tag.deleteArtworkField()
                pictures.forEach(tag::addField)
            }
        }
        is AbstractID3v2Tag -> tag.applyId3(changes)
        is WavTag -> {
            if (!tag.isExistingId3Tag) {
                tag.setID3Tag(WavTag.createDefaultID3Tag())
                tag.syncToId3FromInfoIfEmpty()
            }
            tag.getID3Tag().applyId3(changes)
            if (tag.isExistingInfoTag) tag.syncToInfoFromId3Overwrite()
        }
        is AiffTag -> {
            if (tag.getID3Tag() == null) tag.setID3Tag(AiffTag.createDefaultID3Tag())
            tag.getID3Tag().applyId3(changes)
        }
        else -> throw IOException("JAudioTagger cannot edit a ${tag.javaClass.simpleName}")
    }
    audioFile.commit()
}

private fun AbstractID3v2Tag.applyId3(changes: SongTagChanges) {
    Id3TagFields(this).applyText(changes)
    applyNativeRating(changes.customMetadata.rating, MetadataTagFamily.ID3)
    changes.coverArt?.let { cover ->
        val frameId = if (this is ID3v22Tag) "PIC" else "APIC"
        val pictures = withCover(cover, getFields(frameId)) {
            ((it as? AbstractID3v2Frame)?.body as? FrameBodyAPIC)?.pictureType
        }
        removeFrame(frameId)
        if (pictures.isNotEmpty()) setFrame(frameId, pictures)
    }
}

private fun FlacTag.applyCover(cover: CoverArtUpdate) {
    val image = cover.newImage
    val pictures = if (image == null) {
        emptyList()
    } else {
        val (width, height) = cover.imageSize()
        val field = createArtworkField(
            image, PICTURE_TYPE_FRONT_COVER, cover.mimeType, COVER_DESCRIPTION, width, height, 0, 0
        ) as MetadataBlockDataPicture
        withFrontCover(images.toList(), field) { it.pictureType }
    }
    deleteArtworkField()
    pictures.forEach(::addField)
}

private fun Tag.withCover(cover: CoverArtUpdate, pictures: List<TagField>, typeOf: (TagField) -> Int?): List<TagField> {
    val image = cover.newImage ?: return emptyList()
    val field = createField(
        AndroidArtwork().apply {
            binaryData = image
            mimeType = cover.mimeType
            description = COVER_DESCRIPTION
            pictureType = PICTURE_TYPE_FRONT_COVER
        }
    )
    return withFrontCover(pictures.toList(), field, typeOf)
}

/** Writes the rating to the field players read it from: POPM in ID3 tags, "rate" in MP4 ones. */
private fun Tag.applyNativeRating(rating: MetadataValueUpdate<Int>, family: MetadataTagFamily) {
    if (rating is MetadataValueUpdate.Keep) return
    deleteField(FieldKey.RATING)
    // Older versions and other taggers may have written a text field instead.
    if (this is AbstractID3v2Tag) Id3TagFields(this).removeTextFrames(RATING)
    if (this is Mp4Tag) Mp4TagFields(this).removeItunesFields(RATING)
    if (rating is MetadataValueUpdate.Set) setField(FieldKey.RATING, encodeRatingForTag(rating.value, family))
}

private class VorbisCommentTagFields(private val tag: VorbisCommentTag) : TagFields {
    override val names: Collection<String>
        get() = tag.fields.asSequence().mapTo(LinkedHashSet()) { it.id }

    override fun get(name: String): List<String> = names.filter { it.equals(name, ignoreCase = true) }
        .flatMap { tag.getFields(it) }
        .map { (it as TagTextField).content }

    override fun set(name: String, values: List<String>) {
        names.filter { it.equals(name, ignoreCase = true) }.forEach { tag.deleteField(it) }
        values.forEach { tag.addField(name, it) }
    }
}

/**
 * A tag whose standard fields JAudioTagger reaches by [FieldKey] and whose other fields have free
 * names. A name is looked up as both, since taggers also store standard fields under free names.
 */
private abstract class NamedAndStandardFields(protected val tag: Tag) : TagFields {
    protected abstract val freeNames: Collection<String>
    protected abstract fun freeValues(name: String): List<String>
    protected abstract fun removeFree(name: String)
    protected abstract fun addFree(name: String, value: String)

    override val names: Collection<String> get() = freeNames + LYRICS

    override fun get(name: String): List<String> {
        val standard = when (name) {
            TRACK_NUMBER -> listOfNotNull(number(FieldKey.TRACK, FieldKey.TRACK_TOTAL))
            DISC_NUMBER -> listOfNotNull(number(FieldKey.DISC_NO, FieldKey.DISC_TOTAL))
            else -> standardFieldKey(name)?.let(tag::getAll).orEmpty()
        }
        return standard.filter { it.isNotBlank() } + freeValues(name)
    }

    override fun set(name: String, values: List<String>) {
        val key = standardFieldKey(name)
        if (key != null) tag.deleteField(key)
        removeFree(name)
        when (name) {
            TRACK_NUMBER -> setNumber(FieldKey.TRACK, FieldKey.TRACK_TOTAL, values)
            DISC_NUMBER -> setNumber(FieldKey.DISC_NO, FieldKey.DISC_TOTAL, values)
            else -> values.forEach { if (key != null) tag.addField(key, it) else addFree(name, it) }
        }
    }

    private fun number(number: FieldKey, total: FieldKey): String? =
        tag.getFirst(number).ifBlank { null }?.substringBefore('/')?.toIntOrNull()
            ?.let { numberWithTotal(it, tag.getFirst(total)) }

    private fun setNumber(number: FieldKey, total: FieldKey, values: List<String>) {
        // Without this, removing the number leaves a "0/12".
        tag.deleteField(total)
        val value = values.firstOrNull() ?: return
        tag.setField(number, value.substringBefore('/'))
        if ('/' in value) tag.setField(total, value.substringAfter('/'))
    }

    private companion object {
        const val LYRICS = "LYRICS"
        const val TRACK_NUMBER = "TRACKNUMBER"
        const val DISC_NUMBER = "DISCNUMBER"
    }
}

private class Id3TagFields(private val id3: AbstractID3v2Tag) : NamedAndStandardFields(id3) {
    private val frameId = if (id3 is ID3v22Tag) "TXX" else "TXXX"

    private fun bodies() = id3.getFields(frameId).mapNotNull { (it as? AbstractID3v2Frame)?.body as? FrameBodyTXXX }

    override val freeNames get() = bodies().map { it.description }

    override fun freeValues(name: String) =
        bodies().filter { it.description.equals(name, ignoreCase = true) }.map { it.text }

    override fun removeFree(name: String) = removeTextFrames(name)

    fun removeTextFrames(name: String) {
        val frames = id3.getFields(frameId)
        val kept = frames.filterNot { frame ->
            ((frame as? AbstractID3v2Frame)?.body as? FrameBodyTXXX)?.description.equals(name, ignoreCase = true)
        }
        if (kept.size == frames.size) return
        id3.removeFrame(frameId)
        if (kept.isNotEmpty()) id3.setFrame(frameId, kept)
    }

    override fun addFree(name: String, value: String) {
        val frame = id3.createFrame(frameId)
        frame.body = FrameBodyTXXX().apply {
            description = name
            text = value
        }
        id3.addField(frame)
    }
}

private class Mp4TagFields(private val mp4: Mp4Tag) : NamedAndStandardFields(mp4) {
    private fun ids() = mp4.fields.asSequence().mapTo(LinkedHashSet()) { it.id }.filter { it.startsWith(ID_PREFIX) }

    override val freeNames get() = ids().map { it.removePrefix(ID_PREFIX) }

    override fun freeValues(name: String) = ids().filter { it.isCalled(name) }
        .flatMap { mp4.getFields(it) }
        .mapNotNull { (it as? TagTextField)?.content }

    override fun removeFree(name: String) = removeItunesFields(name)

    fun removeItunesFields(name: String) = ids().filter { it.isCalled(name) }.forEach { mp4.deleteField(it) }

    override fun addFree(name: String, value: String) {
        mp4.addField(Mp4TagReverseDnsField(ID_PREFIX + name, MP4_ITUNES_MEAN, name, value))
    }

    private fun String.isCalled(name: String) = removePrefix(ID_PREFIX).equals(name, ignoreCase = true)

    private companion object {
        const val ID_PREFIX = "----:$MP4_ITUNES_MEAN:"
    }
}

/** JAudioTagger's key for a field called [name] in TagLib, whose names the editor shows. */
private fun standardFieldKey(name: String): FieldKey? = TAGLIB_NAMES[name]
    ?: runCatching { FieldKey.valueOf(name.replace(Regex("[ .-]+"), "_")) }.getOrNull()

private val TAGLIB_NAMES = mapOf(
    "ALBUMARTIST" to FieldKey.ALBUM_ARTIST,
    "ALBUMARTISTSORT" to FieldKey.ALBUM_ARTIST_SORT,
    "ALBUMSORT" to FieldKey.ALBUM_SORT,
    "ARTISTSORT" to FieldKey.ARTIST_SORT,
    "COMPOSERSORT" to FieldKey.COMPOSER_SORT,
    "DATE" to FieldKey.YEAR,
    "DISCNUMBER" to FieldKey.DISC_NO,
    "DISCSUBTITLE" to FieldKey.DISC_SUBTITLE,
    "ENCODEDBY" to FieldKey.ENCODER,
    "INITIALKEY" to FieldKey.KEY,
    "LABEL" to FieldKey.RECORD_LABEL,
    "TITLESORT" to FieldKey.TITLE_SORT,
    "TRACKNUMBER" to FieldKey.TRACK
)
