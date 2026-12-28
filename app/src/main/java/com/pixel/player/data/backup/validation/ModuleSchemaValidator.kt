package com.pixel.player.data.backup.validation

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupValidationResult
import com.pixel.player.data.backup.model.Severity
import com.pixel.player.data.backup.model.ValidationError
import java.io.IOException
import java.io.Reader
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Checks the shape of a section's JSON. Entries are read one at a time, so a large section is
 * never held in memory as a whole.
 */
@Singleton
class ModuleSchemaValidator @Inject constructor(
    private val contentSanitizer: ContentSanitizer
) {
    private data class NumericFieldResult(
        val present: Boolean,
        val value: Long?
    )

    /** Collects the problems of one section. */
    private class Problems(private val module: String) {
        val errors = mutableListOf<ValidationError>()

        fun error(code: String, message: String) {
            errors += ValidationError(code, message, module = module)
        }

        fun warn(code: String, message: String) {
            errors += ValidationError(code, message, module = module, severity = Severity.WARNING)
        }
    }

    companion object {
        const val MAX_STRING_LENGTH = 50_000
        const val MAX_ENTRIES_PER_MODULE = 1_000_000
        private val VALID_PREF_TYPES = setOf("string", "int", "long", "boolean", "float", "double", "string_set")
    }

    fun validate(section: BackupSection, payload: Reader): BackupValidationResult {
        val problems = Problems(section.key)
        val json = JsonReader(payload)
        try {
            when {
                json.peek() == JsonToken.BEGIN_ARRAY -> {
                    val engagementSongIds = HashSet<String>()
                    readEntries(json, section.key, problems) { index, entry ->
                        validateEntry(section, index, entry, engagementSongIds, problems)
                    }
                }
                section == BackupSection.PLAYLISTS && json.peek() == JsonToken.BEGIN_OBJECT ->
                    validatePlaylists(json, problems)
                section == BackupSection.PLAYLISTS -> problems.error(
                    "INVALID_PLAYLISTS_PAYLOAD",
                    "Module '${section.key}' should be a JSON object or legacy array."
                )
                else -> problems.error("NOT_ARRAY", "Module '${section.key}' should be a JSON array.")
            }
            if (problems.errors.none { it.severity == Severity.ERROR } && json.peek() != JsonToken.END_DOCUMENT) {
                problems.error("INVALID_JSON", "Module '${section.key}' has data after its end.")
            }
        } catch (e: IOException) {
            problems.error("INVALID_JSON", "Module '${section.key}' contains invalid JSON: ${e.message}")
        } catch (e: JsonParseException) {
            problems.error("INVALID_JSON", "Module '${section.key}' contains invalid JSON: ${e.message}")
        }
        return if (problems.errors.isEmpty()) BackupValidationResult.Valid else BackupValidationResult.Invalid(problems.errors)
    }

    /** Reads the array [json] is at. Stops with an error when it has too many entries. */
    private inline fun readEntries(
        json: JsonReader,
        name: String,
        problems: Problems,
        onEntry: (index: Int, entry: JsonElement) -> Unit
    ) {
        json.beginArray()
        var index = 0
        while (json.hasNext()) {
            if (index >= MAX_ENTRIES_PER_MODULE) {
                problems.error("TOO_MANY_ENTRIES", "'$name' has more than $MAX_ENTRIES_PER_MODULE entries.")
                return
            }
            onEntry(index++, JsonParser.parseReader(json))
        }
        json.endArray()
    }

    private fun validateEntry(
        section: BackupSection,
        index: Int,
        entry: JsonElement,
        engagementSongIds: MutableSet<String>,
        problems: Problems
    ) {
        if (!entry.isJsonObject) {
            if (section == BackupSection.ENGAGEMENT_STATS) {
                problems.warn("INVALID_ENGAGEMENT_ENTRY", "EngagementStats[$index]: entry is not a JSON object")
            }
            return
        }
        val obj = entry.asJsonObject
        when (section) {
            BackupSection.FAVORITES -> validateFavorite(index, obj, problems)
            BackupSection.LYRICS -> validateLyrics(index, obj, problems)
            BackupSection.SEARCH_HISTORY -> validateSearchHistory(index, obj, problems)
            BackupSection.ENGAGEMENT_STATS -> validateEngagementStats(index, obj, engagementSongIds, problems)
            BackupSection.PLAYBACK_HISTORY -> validatePlaybackEvent(index, obj, problems)
            BackupSection.ARTIST_IMAGES -> validateArtistImage(index, obj, problems)
            BackupSection.TRANSITIONS -> validateTransition(index, obj, problems)
            BackupSection.AUDIO_BOOKMARKS -> validateAudioBookmark(index, obj, problems)
            BackupSection.HIDDEN_SONGS -> validateHiddenSong(index, obj, problems)
            // Only backups from before playlists had their own format have them as an array.
            BackupSection.PLAYLISTS,
            BackupSection.GLOBAL_SETTINGS,
            BackupSection.QUICK_FILL,
            BackupSection.EQUALIZER -> validatePreference(index, obj, problems)
        }
    }

    private fun validatePlaylists(json: JsonReader, problems: Problems) {
        json.beginObject()
        while (json.hasNext()) {
            val name = json.nextName()
            when {
                name == "playlists" && json.peek() == JsonToken.BEGIN_ARRAY ->
                    readEntries(json, name, problems) { index, entry -> validatePlaylist(index, entry, problems) }
                name == "playlistsSortOption" && json.peek() == JsonToken.STRING ->
                    if (json.nextString().length > 200) {
                        problems.warn("INVALID_SORT_OPTION", "playlistsSortOption looks invalid (too long).")
                    }
                else -> json.skipValue()
            }
            if (problems.errors.any { it.severity == Severity.ERROR }) return
        }
        json.endObject()
    }

    private fun validatePlaylist(index: Int, entry: JsonElement, problems: Problems) {
        if (!entry.isJsonObject) {
            problems.warn("INVALID_PLAYLIST_ENTRY", "Playlists[$index]: not a JSON object")
            return
        }
        val obj = entry.asJsonObject
        if (readStringField(obj, "id").isNullOrBlank()) {
            problems.warn("MISSING_PLAYLIST_ID", "Playlists[$index]: missing id")
        }
        if (readStringField(obj, "name").isNullOrBlank()) {
            problems.warn("MISSING_PLAYLIST_NAME", "Playlists[$index]: missing name")
        }
    }

    private fun validateFavorite(index: Int, obj: JsonObject, problems: Problems) {
        // Server songs have negative ids.
        val songId = readNumericField(obj, "songId", "song_id").value
        if (songId == null || songId == 0L) {
            problems.warn("INVALID_SONG_ID", "Favorites[$index]: invalid songId")
        }
    }

    private fun validateLyrics(index: Int, obj: JsonObject, problems: Problems) {
        if (readStringField(obj, "content").orEmpty().length > MAX_STRING_LENGTH) {
            problems.warn("LYRICS_TOO_LONG", "Lyrics[$index]: content exceeds max length")
        }
    }

    private fun validateSearchHistory(index: Int, obj: JsonObject, problems: Problems) {
        if (readStringField(obj, "query").orEmpty().length > 500) {
            problems.warn("QUERY_TOO_LONG", "SearchHistory[$index]: query exceeds 500 chars")
        }
    }

    private fun validateEngagementStats(
        index: Int,
        obj: JsonObject,
        seenSongIds: MutableSet<String>,
        problems: Problems
    ) {
        val songId = readStringField(obj, "songId", "song_id")?.trim()
        if (songId.isNullOrEmpty()) {
            problems.warn("MISSING_SONG_ID", "EngagementStats[$index]: missing songId")
        } else if (!seenSongIds.add(songId)) {
            problems.warn("DUPLICATE_SONG_ID", "EngagementStats[$index]: duplicate songId '$songId'")
        }

        val playCount = readNumericField(obj, "play_count", "playCount", "score", "plays")
        if (playCount.present && playCount.value == null) {
            problems.warn("INVALID_PLAY_COUNT", "EngagementStats[$index]: play count is not numeric")
        } else if ((playCount.value ?: 0L) < 0L) {
            problems.warn("NEGATIVE_PLAY_COUNT", "EngagementStats[$index]: negative play count")
        }

        val totalDuration = readNumericField(
            obj,
            "total_play_duration_ms",
            "totalPlayDurationMs",
            "totalDuration",
            "total_duration",
            "durationMs",
            "duration_ms"
        )
        if (totalDuration.present && totalDuration.value == null) {
            problems.warn("INVALID_TOTAL_DURATION", "EngagementStats[$index]: total duration is not numeric")
        } else if ((totalDuration.value ?: 0L) < 0L) {
            problems.warn("NEGATIVE_TOTAL_DURATION", "EngagementStats[$index]: negative total duration")
        }

        val lastPlayed = readNumericField(
            obj,
            "last_played_timestamp",
            "lastPlayedTimestamp",
            "lastPlayedAt",
            "last_played_at",
            "timestamp"
        )
        if (lastPlayed.present && lastPlayed.value == null) {
            problems.warn("INVALID_LAST_PLAYED_TIMESTAMP", "EngagementStats[$index]: last played timestamp is not numeric")
        } else if ((lastPlayed.value ?: 0L) < 0L) {
            problems.warn("NEGATIVE_LAST_PLAYED_TIMESTAMP", "EngagementStats[$index]: negative last played timestamp")
        }
    }

    private fun validatePlaybackEvent(index: Int, obj: JsonObject, problems: Problems) {
        if ((readNumericField(obj, "durationMs").value ?: 0L) < 0L) {
            problems.warn("NEGATIVE_DURATION", "PlaybackHistory[$index]: negative duration")
        }
    }

    private fun validateArtistImage(index: Int, obj: JsonObject, problems: Problems) {
        val imageUrl = readStringField(obj, "imageUrl").orEmpty()
        if (imageUrl.isNotEmpty() && !imageUrl.startsWith("https://")) {
            problems.warn("INSECURE_URL", "ArtistImages[$index]: URL is not HTTPS")
        }
        if (imageUrl.length > 2000) {
            problems.warn("URL_TOO_LONG", "ArtistImages[$index]: URL exceeds 2000 chars")
        }
    }

    private fun validateTransition(index: Int, obj: JsonObject, problems: Problems) {
        val settings = obj.get("settings")?.takeIf { it.isJsonObject }?.asJsonObject ?: return
        if ((readNumericField(settings, "durationMs").value ?: 0L) !in 0L..30_000L) {
            problems.warn("INVALID_TRANSITION_DURATION", "Transitions[$index]: duration out of range")
        }
    }

    private fun validateAudioBookmark(index: Int, obj: JsonObject, problems: Problems) {
        if (readStringField(obj, "songId", "song_id").isNullOrBlank()) {
            problems.warn("MISSING_SONG_ID", "AudioBookmarks[$index]: missing songId")
        }
        val timestamp = readNumericField(obj, "timestampMs", "timestamp_ms")
        if (timestamp.present && (timestamp.value == null || timestamp.value < 0)) {
            problems.warn("INVALID_TIMESTAMP", "AudioBookmarks[$index]: invalid timestampMs")
        }
    }

    private fun validateHiddenSong(index: Int, obj: JsonObject, problems: Problems) {
        if ((readNumericField(obj, "songId").value ?: 0L) <= 0L) {
            problems.warn("INVALID_SONG_ID", "HiddenSongs[$index]: invalid songId")
        }
    }

    private fun validatePreference(index: Int, obj: JsonObject, problems: Problems) {
        if (readStringField(obj, "key").isNullOrBlank()) {
            problems.warn("MISSING_PREF_KEY", "Preference[$index]: missing key")
        }
        val type = readStringField(obj, "type")
        if (type !in VALID_PREF_TYPES) {
            problems.warn("INVALID_PREF_TYPE", "Preference[$index]: invalid type '$type'")
        }
    }

    private fun readStringField(obj: JsonObject, vararg keys: String): String? {
        return keys.asSequence()
            .mapNotNull { key ->
                obj.get(key)
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asString
            }
            .firstOrNull()
    }

    private fun readNumericField(obj: JsonObject, vararg keys: String): NumericFieldResult {
        keys.forEach { key ->
            val primitive = obj.get(key)
                ?.takeIf { it.isJsonPrimitive }
                ?.asJsonPrimitive
                ?: return@forEach
            return when {
                primitive.isNumber -> NumericFieldResult(present = true, value = primitive.asNumber.toLong())
                primitive.isString -> NumericFieldResult(present = true, value = primitive.asString.toLongOrNull())
                else -> NumericFieldResult(present = true, value = null)
            }
        }
        return NumericFieldResult(present = false, value = null)
    }
}
