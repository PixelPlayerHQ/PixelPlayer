package com.pixel.player.utils

import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.ParcelFileDescriptor
import com.kyant.taglib.TagLib
import com.pixel.player.data.database.MusicDao
import java.io.File
import java.util.Locale
import timber.log.Timber

data class AudioMeta(
    val mimeType: String?,
    val bitrate: Int?,
    val sampleRate: Int?
)

object AudioMetaUtils {

    /**
     * Returns audio metadata for a given file path.
     * Tries MediaMetadataRetriever first, then falls back to MediaExtractor. What neither can tell,
     * for example because the song is on a server, comes from the library.
     */
    suspend fun getAudioMetadata(musicDao: MusicDao, id: Long, filePath: String, deepScan: Boolean): AudioMeta {
        val cached = if (deepScan) null else musicDao.getAudioMetadataById(id)
        if (cached != null &&
            cached.mimeType != null &&
            cached.bitrate != null &&
            cached.sampleRate != null
        )
            return cached

        val file = File(filePath)
        if (!file.exists() || !file.canRead()) return cached ?: AudioMeta(null, null, null)

        var mimeType: String? = null
        var bitrate: Int? = null
        var sampleRate: Int? = null

        MediaMetadataRetrieverPool.withRetriever { retriever ->
            try {
                retriever.setDataSource(filePath)
                mimeType = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
                sampleRate = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
                } else {
                    null
                }
            } catch (e: Exception) {
                Timber.tag("AudioMetaUtils").w("Retriever failed for $filePath: ${e.message}")
            }
        }

        if (mimeType == null || sampleRate == null || bitrate == null) {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(filePath)
                for (i in 0 until extractor.trackCount) {
                    val format: MediaFormat = extractor.getTrackFormat(i)
                    val trackMime = format.getString(MediaFormat.KEY_MIME)
                    if (trackMime?.startsWith("audio/") == true) {
                        mimeType = mimeType ?: trackMime
                        sampleRate = sampleRate ?: if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        } else null
                        bitrate = bitrate ?: if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            format.getInteger(MediaFormat.KEY_BIT_RATE)
                        } else null
                        break
                    }
                }
            } catch (e: Exception) {
                Timber.tag("AudioMetaUtils").w("Extractor failed for $filePath: ${e.message}")
            } finally {
                extractor.release()
            }
        }

        return AudioMeta(
            mimeType = mimeType ?: cached?.mimeType,
            bitrate = bitrate ?: cached?.bitrate,
            sampleRate = sampleRate ?: cached?.sampleRate
        )
    }

    /**
     * The bitrate and sample rate of a file from its headers. Does without the platform's media
     * extractors that [getAudioMetadata] starts for each file, so every library scan can use it.
     */
    fun readTagLibAudioMeta(filePath: String): AudioMeta {
        val properties = ParcelFileDescriptor.open(File(filePath), ParcelFileDescriptor.MODE_READ_ONLY).use { file ->
            TagLib.getAudioProperties(file.dup().detachFd())
        }
        return AudioMeta(
            mimeType = null,
            bitrate = properties?.bitrate?.takeIf { it > 0 }?.let { it * 1000 },
            sampleRate = properties?.sampleRate?.takeIf { it > 0 }
        )
    }

    /**
     * MediaStore and MediaMetadataRetriever report Ogg Opus files with the container MIME type
     * (audio/ogg), which is indistinguishable from Ogg Vorbis; the .opus extension disambiguates.
     */
    fun resolveCodecMimeType(mimeType: String?, filePath: String?): String? {
        val normalized = mimeType?.trim()?.lowercase(Locale.ROOT)?.substringBefore(';')
        val isOggContainer = normalized == "audio/ogg" || normalized == "application/ogg"
        val isOpusFile = filePath?.substringAfterLast('.', "")?.equals("opus", ignoreCase = true) == true
        return if (isOggContainer && isOpusFile) "audio/opus" else mimeType
    }

    fun mimeTypeToFormat(mimeType: String?): String {
        val normalized = mimeType
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.substringBefore(';')
            ?: return "-"

        if (normalized.isBlank()) return "-"

        return when {
            normalized == "audio/mpeg" ||
                normalized == "audio/mp3" ||
                normalized == "audio/x-mp3" ||
                normalized == "audio/mpeg3" -> "mp3"

            normalized == "audio/flac" ||
                normalized == "audio/x-flac" -> "flac"

            normalized == "audio/wav" ||
                normalized == "audio/x-wav" ||
                normalized == "audio/wave" ||
                normalized == "audio/vnd.wave" -> "wav"

            normalized == "audio/ogg" ||
                normalized == "application/ogg" ||
                normalized == "audio/vorbis" ||
                normalized == "audio/x-vorbis" -> "ogg"

            normalized == "audio/opus" ||
                normalized == "audio/x-opus" -> "opus"

            normalized == "audio/mp4" ||
                normalized == "audio/m4a" ||
                normalized == "audio/x-m4a" ||
                normalized == "audio/mp4a-latm" -> "m4a"

            normalized == "audio/aac" ||
                normalized == "audio/aacp" -> "aac"

            normalized == "audio/amr" ||
                normalized == "audio/amr-wb" ||
                normalized == "audio/3gpp" -> "amr"

            normalized == "audio/evrc" ||
                normalized == "audio/x-evrc" -> "evrc"

            normalized == "audio/qcelp" ||
                normalized == "audio/x-qcelp" -> "qcelp"

            normalized == "audio/x-ima-adpcm" ||
                normalized == "audio/ima-adpcm" -> "ima"

            normalized == "audio/alac" ||
                normalized == "audio/x-alac" -> "alac"

            normalized == "audio/aiff" ||
                normalized == "audio/x-aiff" ||
                normalized == "audio/aif" ||
                normalized == "audio/x-aifc" -> "aiff"

            normalized == "audio/x-ms-wma" ||
                normalized == "audio/wma" -> "wma"

            normalized == "audio/ac3" ||
                normalized == "audio/eac3" ||
                normalized == "audio/eac3-joc" -> "ac3"

            normalized == "audio/vnd.dts" ||
                normalized == "audio/vnd.dts.hd" -> "dts"

            normalized == "audio/midi" ||
                normalized == "audio/x-midi" ||
                normalized == "audio/sp-midi" ||
                normalized == "audio/x-mid" -> "midi"

            normalized.contains("mp4a") -> "m4a"
            normalized.contains("flac") -> "flac"
            normalized.contains("opus") -> "opus"
            normalized.contains("vorbis") || normalized.contains("ogg") -> "ogg"
            normalized.contains("wav") || normalized.contains("wave") -> "wav"
            normalized.contains("aac") -> "aac"
            normalized.contains("mpeg") || normalized.contains("mp3") -> "mp3"
            normalized.contains("amr") -> "amr"
            normalized.contains("alac") -> "alac"
            normalized.contains("aiff") || normalized.contains("aif") -> "aiff"
            normalized.contains("wma") -> "wma"
            normalized.contains("dts") -> "dts"
            normalized.contains("eac3") || normalized.contains("ac3") -> "ac3"
            normalized.contains("midi") || normalized.contains("x-mid") -> "midi"
            normalized.startsWith("audio/") -> normalized.substringAfter("audio/").ifBlank { "-" }
            else -> "-"
        }
    }
}
