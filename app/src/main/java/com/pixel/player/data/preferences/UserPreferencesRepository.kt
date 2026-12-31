package com.pixel.player.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.media3.common.Player
import com.pixel.player.data.diagnostics.AdvancedPerformanceDiagnostics
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.data.model.SongIdMoveBatch
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.FolderSource
import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.AudioOutputMode
import com.pixel.player.data.model.TransitionSettings
import com.pixel.player.data.service.SleepTimerRequest
import com.pixel.player.data.equalizer.EqualizerPreset
import com.pixel.player.data.model.SongMenu
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.playlist.moveInCustomOrder
import com.pixel.player.data.update.UpdateChannel
import com.pixel.player.utils.PlaybackSpeedUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.text.get
import kotlin.text.set
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

val Context.dataStore: DataStore<Preferences> by crashSafePreferencesDataStore(
    name = "settings",
    afterDamage = { UserPreferencesRepository.settingsAfterDamage() }
)

object ThemePreference {
    const val DEFAULT = "default"
    const val DYNAMIC = "dynamic"
    const val ALBUM_ART = "album_art"
    const val GLOBAL = "global"
}

object AppThemeMode {
    const val FOLLOW_SYSTEM = "follow_system"
    const val LIGHT = "light"
    const val DARK = "dark"
}

const val MIN_NAV_BAR_CORNER_RADIUS = 0
const val MAX_NAV_BAR_CORNER_RADIUS = 60
const val DEFAULT_NAV_BAR_CORNER_RADIUS = 32

/** Copies of a few settings that have to be read synchronously, before DataStore is loaded. */
internal const val FAST_FLAGS_PREFS_NAME = "pixelplayer_fast_flags"

internal fun sanitizeNavBarCornerRadius(radius: Int): Int =
        radius.coerceIn(MIN_NAV_BAR_CORNER_RADIUS, MAX_NAV_BAR_CORNER_RADIUS)

/**
 * Length of the volume fades on play and on pause. The default keeps the fade the app has always
 * had; 0 disables it, so the audio starts or stops instantly.
 */
const val DEFAULT_PLAY_PAUSE_FADE_DURATION_MS = 500
const val MAX_PLAY_PAUSE_FADE_DURATION_MS = 2000

data class PlayPauseFadeDurations(
    val playMs: Int = DEFAULT_PLAY_PAUSE_FADE_DURATION_MS,
    val pauseMs: Int = DEFAULT_PLAY_PAUSE_FADE_DURATION_MS
)

internal fun sanitizePlayPauseFadeDurationMs(durationMs: Int): Int =
        durationMs.coerceIn(0, MAX_PLAY_PAUSE_FADE_DURATION_MS)

/**
 * Album art quality settings for developer options.
 * Controls maximum resolution for album artwork in player view.
 * Thumbnails in lists always use low resolution for performance.
 *
 * @property maxSize Maximum size in pixels (0 = original size)
 * @property label Human-readable label for UI
 */
enum class AlbumArtQuality(val maxSize: Int, val label: String) {
    LOW(256, "Low (256px) - Better performance"),
    MEDIUM(512, "Medium (512px) - Balanced"),
    HIGH(800, "High (800px) - Best quality"),
    ORIGINAL(0, "Original - Maximum quality")
}

data class AdvancedPerformanceDiagnosticsSettings(
    val enabled: Boolean,
    val sessionStartedEpochMs: Long?,
    val expiresAtEpochMs: Long?
) {
    fun isActive(nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        enabled && expiresAtEpochMs?.let { nowEpochMs < it } == true
}

const val SETTINGS_SEARCH_HISTORY_LIMIT = 6

/** The search field is single-line, so a line break can never occur inside an entry. */
private const val SEARCH_HISTORY_SEPARATOR = '\n'

internal data class LocalAlbumGroupingSettings(
    val byTitle: Boolean = false,
    val indexVersion: String = "false:0",
    val requiresReindex: Boolean = false
)

/** The settings that decide which artists a tag names and which artist an album belongs to. */
internal data class ArtistSettings(
    val delimiters: List<String>,
    val wordDelimiters: List<String>,
    val extractFromTitle: Boolean,
    val groupByAlbumArtist: Boolean
)

@Singleton
class UserPreferencesRepository(
        private val dataStore: DataStore<Preferences>,
        private val json: Json,
        playbackQueueSnapshotFile: File? = null,
        private val fastFlagsPrefs: SharedPreferences? = null
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        dataStore: DataStore<Preferences>,
        json: Json
    ) : this(
        dataStore = dataStore,
        json = json,
        playbackQueueSnapshotFile = File(context.filesDir, "playback_queue_snapshot.json"),
        fastFlagsPrefs = context.applicationContext.getSharedPreferences(FAST_FLAGS_PREFS_NAME, Context.MODE_PRIVATE)
    )

    private inline fun <T> jsonPrefFlow(
        key: Preferences.Key<String>,
        crossinline decode: (String?) -> T
    ): Flow<T> = dataStore.data
        .map { it[key] }
        .distinctUntilChanged()
        .map { decode(it) }
        .distinctUntilChanged()

    private val playbackQueueSnapshotStore =
        playbackQueueSnapshotFile?.let { PlaybackQueueSnapshotStore(it, json, dataStore) }

    private val backupExcludedKeyNames = setOf(
        PreferencesKeys.INITIAL_SETUP_DONE.name,
        // Describes this device's artwork cache, not a user choice — restoring another
        // device's value would misreport what the local cache was built from.
        PreferencesKeys.FOLDER_ALBUM_ART_CACHE_STATE.name,
        // Describes which text repair this install's library database went through, not a user
        // choice — restoring another device's value could skip or repeat the repair here.
        PreferencesKeys.METADATA_CHARSET_REPAIR_VERSION.name,
        PreferencesKeys.EMBEDDED_TAG_SCAN_VERSION.name,
        PreferencesKeys.LOCAL_ALBUM_GROUPING_REVISION.name,
        PreferencesKeys.APPLIED_LOCAL_ALBUM_GROUPING_VERSION.name,
        // What this install's library was last scanned with; see requestRescanIfArtistSettingsChanged.
        PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED.name,
        PreferencesKeys.ARTIST_PARSING_VERSION.name,
        PreferencesKeys.LAST_SYNC_TIMESTAMP.name,
        "cloud_download_export_tree_uri",
        "cloud_download_export_tree_name",
        // The queue and the volumes of this device.
        DownloadPreferencesRepository.PAUSED.name,
        DownloadPreferencesRepository.VOLUME_ID.name,
        "listenbrainz_token",
        "lastfm_session_key",
        PreferencesKeys.UPDATE_CHANNEL.name,
        PreferencesKeys.UPDATE_AUTO_CHECK.name,
        PreferencesKeys.UPDATE_LAST_NOTIFIED_VERSION.name,
        PreferencesKeys.LAST_OPENED_VERSION_CODE.name,
        PreferencesKeys.SETTINGS_RESET_NOTICE.name,
        // What was typed into this device's settings search; personal to the device.
        PreferencesKeys.SETTINGS_SEARCH_HISTORY.name,
        // IDs from another device may name different songs, albums or playlists here.
        PreferencesKeys.HOME_PINS.name,
        PreferencesKeys.DAILY_MIX_SONG_IDS.name,
        PreferencesKeys.YOUR_MIX_SONG_IDS.name,
        PreferencesKeys.APPLIED_SONG_ID_MOVES.name,
        PreferencesKeys.LAST_DAILY_MIX_UPDATE.name,
        PreferencesKeys.DAILY_MIX_REPLACED_AT.name,
        // Where the collage's auto-rotate stands, not a choice.
        PreferencesKeys.COLLAGE_LAST_ROTATION_PATTERN.name,
        // The play queue of versions that kept it here, with addresses of that device's songs.
        "playback_queue_snapshot_v1",
        // Folder, playlist links and last synced state on this device. After playlists were
        // restored, only the device's own state shows that their files are the outdated side.
        "m3u_sync_config_v1",
        // Names files this device was given access to.
        "backup_history_json",
        // Icons as resource ids, which every build numbers anew; only backups still have them.
        "custom_genre_icons"
    )

    private object PreferencesKeys {
        val APP_REBRAND_DIALOG_SHOWN = booleanPreferencesKey("app_rebrand_dialog_shown")
        val ALLOWED_DIRECTORIES = stringSetPreferencesKey("allowed_directories")
        val BLOCKED_DIRECTORIES = stringSetPreferencesKey("blocked_directories")
        val INITIAL_SETUP_DONE = booleanPreferencesKey("initial_setup_done")
        val PLAYER_THEME_PREFERENCE = stringPreferencesKey("player_theme_preference_v2")
        val ALBUM_ART_PALETTE_STYLE = stringPreferencesKey("album_art_palette_style_v1")
        val APP_THEME_MODE = stringPreferencesKey("app_theme_mode")
        val FAVORITE_SONG_IDS = stringSetPreferencesKey("favorite_song_ids")
        val USER_PLAYLISTS = stringPreferencesKey("user_playlists_json_v1")
        val PLAYLIST_SONG_ORDER_MODES = stringPreferencesKey("playlist_song_order_modes")
        val PLAYLISTS_CUSTOM_ORDER = stringPreferencesKey("playlists_custom_order")

        val SONGS_SORT_OPTION = stringPreferencesKey("songs_sort_option")
        val SONGS_SECONDARY_SORT_OPTION = stringPreferencesKey("songs_secondary_sort_option")
        val SONGS_SORT_OPTION_MIGRATED = booleanPreferencesKey("songs_sort_option_migrated_v2")
        val ALBUMS_SORT_OPTION = stringPreferencesKey("albums_sort_option")
        val ARTISTS_SORT_OPTION = stringPreferencesKey("artists_sort_option")
        val PLAYLISTS_SORT_OPTION = stringPreferencesKey("playlists_sort_option")
        val FOLDERS_SORT_OPTION = stringPreferencesKey("folders_sort_option")
        val FOLDER_SONGS_SORT_OPTION = stringPreferencesKey("folder_songs_sort_option")
        val GENRES_SORT_OPTION = stringPreferencesKey("genres_sort_option")
        val LIKED_SONGS_SORT_OPTION = stringPreferencesKey("liked_songs_sort_option")

        val LAST_LIBRARY_TAB_INDEX =
                intPreferencesKey("last_library_tab_index")
        val LAST_STORAGE_FILTER = stringPreferencesKey("last_storage_filter")
        val MOCK_GENRES_ENABLED = booleanPreferencesKey("mock_genres_enabled")
        val LAST_DAILY_MIX_UPDATE = longPreferencesKey("last_daily_mix_update")
        val DAILY_MIX_REPLACED_AT = longPreferencesKey("daily_mix_replaced_at")
        val DAILY_MIX_SONG_IDS = stringPreferencesKey("daily_mix_song_ids")
        val YOUR_MIX_SONG_IDS = stringPreferencesKey("your_mix_song_ids")
        val HOME_PINS = stringPreferencesKey("home_pins")
        /** Keys of the [SongIdMoveBatch]es the song ids here already follow. */
        val APPLIED_SONG_ID_MOVES = stringSetPreferencesKey("applied_song_id_moves")
        val NAV_BAR_CORNER_RADIUS = intPreferencesKey("nav_bar_corner_radius")
        val NAV_BAR_STYLE = stringPreferencesKey("nav_bar_style")
        val NAV_BAR_COMPACT_MODE = booleanPreferencesKey("nav_bar_compact_mode")
        val CAROUSEL_STYLE = stringPreferencesKey("carousel_style")
        val SEEKBAR_STYLE = stringPreferencesKey("seekbar_style")
        val LIBRARY_NAVIGATION_MODE = stringPreferencesKey("library_navigation_mode")
        val LAUNCH_TAB = stringPreferencesKey("launch_tab")

        val GLOBAL_TRANSITION_SETTINGS = stringPreferencesKey("global_transition_settings_json")
        val LIBRARY_TABS_ORDER = stringPreferencesKey("library_tabs_order")
        val LIBRARY_TABS_FOLDERS_MIGRATED = booleanPreferencesKey("library_tabs_folders_migrated")
        val LIBRARY_TABS_GENRES_MIGRATED = booleanPreferencesKey("library_tabs_genres_migrated")
        val IS_FOLDERS_PLAYLIST_VIEW = booleanPreferencesKey("is_folders_playlist_view")
        val PLAYLIST_SEARCH_ENABLED = booleanPreferencesKey("playlist_search_enabled")
        val HIDE_LOCAL_MEDIA = booleanPreferencesKey("hide_local_media")
        val FOLDERS_SOURCE = stringPreferencesKey("folders_source")
        val NAVIDROME_SELECTED_MUSIC_FOLDER_IDS =
                stringSetPreferencesKey("navidrome_selected_music_folder_ids")
        val JELLYFIN_SELECTED_LIBRARY_IDS =
                stringSetPreferencesKey("jellyfin_selected_library_ids")
        val JELLYFIN_SYNC_FAVORITES = booleanPreferencesKey("jellyfin_sync_favorites")
        val NAVIDROME_SYNC_PLAY_QUEUE = booleanPreferencesKey("navidrome_sync_play_queue")
        val FOLDER_BACK_GESTURE_NAVIGATION = booleanPreferencesKey("folder_back_gesture_navigation")
        val USE_SMOOTH_CORNERS = booleanPreferencesKey("use_smooth_corners")
        val KEEP_PLAYING_IN_BACKGROUND = booleanPreferencesKey("keep_playing_in_background")
        val KEEP_SCREEN_AWAKE_WHILE_PLAYING =
                booleanPreferencesKey("keep_screen_awake_while_playing")
        val IS_CROSSFADE_ENABLED = booleanPreferencesKey("is_crossfade_enabled")
        val AUDIO_OUTPUT_MODE = stringPreferencesKey("audio_output_mode_v1")
        val SMART_CROSSFADE_ENABLED = booleanPreferencesKey("smart_crossfade_enabled")
        val HI_FI_MODE_ENABLED = booleanPreferencesKey("hi_fi_mode_enabled")
        val CROSSFADE_DURATION = intPreferencesKey("crossfade_duration")
        /** The length of both fades from before they had one each; still read where those are unset. */
        val PLAY_PAUSE_FADE_DURATION = intPreferencesKey("play_pause_fade_duration_ms")
        val PLAY_FADE_DURATION = intPreferencesKey("play_fade_duration_ms")
        val PAUSE_FADE_DURATION = intPreferencesKey("pause_fade_duration_ms")
        val LAST_SLEEP_TIMER_MINUTES = intPreferencesKey("last_sleep_timer_minutes")
        val SLEEP_TIMER_REQUEST_MINUTES = intPreferencesKey("sleep_timer_request_minutes")
        val SLEEP_TIMER_REQUEST_EXPIRES_AT = longPreferencesKey("sleep_timer_request_expires_at")
        val PLAYBACK_SPEED = androidx.datastore.preferences.core.floatPreferencesKey("playback_speed")
        val CUSTOM_GENRES = androidx.datastore.preferences.core.stringSetPreferencesKey("custom_genres")
        val CUSTOM_GENRE_ICON_KEYS = stringPreferencesKey("custom_genre_icon_keys")
        val REPEAT_MODE = intPreferencesKey("repeat_mode")
        val IS_SHUFFLE_ON = booleanPreferencesKey("is_shuffle_on")
        val PERSISTENT_SHUFFLE_ENABLED = booleanPreferencesKey("persistent_shuffle_enabled")
        val SHUFFLE_MODE = stringPreferencesKey("shuffle_mode")
        val SHUFFLE_FAVOR_LIKED = booleanPreferencesKey("shuffle_favor_liked")
        val SHUFFLE_SPREAD_ARTISTS = booleanPreferencesKey("shuffle_spread_artists")
        val ALLOW_AUTOMATION_APPS = booleanPreferencesKey("allow_automation_apps")
        val SEARCH_CONTINUOUS_PLAYBACK = booleanPreferencesKey("search_continuous_playback")
        val RESUME_ON_HEADSET_RECONNECT = booleanPreferencesKey("resume_on_headset_reconnect")
        val BLUETOOTH_AUTOPLAY = booleanPreferencesKey("bluetooth_autoplay")
        val BLUETOOTH_AUTOPLAY_SOURCE = stringPreferencesKey("bluetooth_autoplay_source")
        val QS_TILE_PLAY_SOURCE = stringPreferencesKey("qs_tile_play_source")
        val SHOW_QUEUE_HISTORY = booleanPreferencesKey("show_queue_history")
        val FULL_PLAYER_SHOW_FILE_INFO = booleanPreferencesKey("full_player_show_file_info")
        val FULL_PLAYER_DELAY_ALL = booleanPreferencesKey("full_player_delay_all")
        val FULL_PLAYER_DELAY_ALBUM = booleanPreferencesKey("full_player_delay_album")
        val FULL_PLAYER_DELAY_METADATA = booleanPreferencesKey("full_player_delay_metadata")
        val FULL_PLAYER_DELAY_PROGRESS = booleanPreferencesKey("full_player_delay_progress")
        val FULL_PLAYER_DELAY_CONTROLS = booleanPreferencesKey("full_player_delay_controls")
        val FULL_PLAYER_PLACEHOLDERS = booleanPreferencesKey("full_player_placeholders")
        val FULL_PLAYER_PLACEHOLDER_TRANSPARENT = booleanPreferencesKey("full_player_placeholder_transparent")
        val FULL_PLAYER_PLACEHOLDERS_ON_CLOSE = booleanPreferencesKey("full_player_placeholders_on_close")
        val FULL_PLAYER_SWITCH_ON_DRAG_RELEASE = booleanPreferencesKey("full_player_switch_on_drag_release")
        val FULL_PLAYER_DELAY_THRESHOLD = intPreferencesKey("full_player_delay_threshold_percent")
        val FULL_PLAYER_CLOSE_THRESHOLD = intPreferencesKey("full_player_close_threshold_percent")
        val USE_PLAYER_SHEET_V2 = booleanPreferencesKey("use_player_sheet_v2")

        val ARTIST_DELIMITERS = stringPreferencesKey("artist_delimiters")
        val ARTIST_WORD_DELIMITERS = stringPreferencesKey("artist_word_delimiters")
        /** Set once a list was saved by a version that leaves it alone; see decodeArtistDelimiters. */
        val ARTIST_DELIMITERS_FINAL = booleanPreferencesKey("artist_delimiters_final")
        val ARTIST_WORD_DELIMITERS_FINAL = booleanPreferencesKey("artist_word_delimiters_final")
        val EXTRACT_ARTISTS_FROM_TITLE = booleanPreferencesKey("extract_artists_from_title")
        val GROUP_BY_ALBUM_ARTIST = booleanPreferencesKey("group_by_album_artist")
        val GROUP_LOCAL_ALBUMS_BY_TITLE = booleanPreferencesKey("group_local_albums_by_title")
        val LOCAL_ALBUM_GROUPING_REVISION = longPreferencesKey("local_album_grouping_revision")
        val APPLIED_LOCAL_ALBUM_GROUPING_VERSION =
            stringPreferencesKey("applied_local_album_grouping_version")
        val ARTIST_ALBUMS_COLLAPSED_BY_DEFAULT =
                booleanPreferencesKey("artist_albums_collapsed_by_default")
        val ARTIST_SETTINGS_RESCAN_REQUIRED =
                booleanPreferencesKey("artist_settings_rescan_required")
        val ARTIST_PARSING_VERSION = intPreferencesKey("artist_parsing_version")

        val BACKUP_INFO_DISMISSED = booleanPreferencesKey("backup_info_dismissed")

        val LAST_SYNC_TIMESTAMP = longPreferencesKey("last_sync_timestamp")
        val METADATA_CHARSET_REPAIR_VERSION = intPreferencesKey("metadata_charset_repair_version")
        val EMBEDDED_TAG_SCAN_VERSION = intPreferencesKey("embedded_tag_scan_version")

        val LYRICS_SYNC_OFFSETS = stringPreferencesKey("lyrics_sync_offsets_json")

        val LYRICS_SOURCE_PREFERENCE = stringPreferencesKey("lyrics_source_preference")
        val EMBEDDED_LYRICS_FALLBACK_POLICY = stringPreferencesKey("embedded_lyrics_fallback_policy")
        val AUTO_SCAN_LRC_FILES = booleanPreferencesKey("auto_scan_lrc_files")
        val EXTERNAL_LYRICS_ENABLED = booleanPreferencesKey("external_lyrics_enabled")
        val EXTERNAL_ARTIST_IMAGES_ENABLED = booleanPreferencesKey("external_artist_images_enabled")

        val ALBUM_ART_QUALITY = stringPreferencesKey("album_art_quality")
        val ALBUM_ART_CACHE_LIMIT_MB = intPreferencesKey("album_art_cache_limit_mb")
        val USE_FOLDER_ALBUM_ART = booleanPreferencesKey("use_folder_album_art")
        val FOLDER_ALBUM_ART_CACHE_STATE = booleanPreferencesKey("folder_album_art_cache_state")
        val TAP_BACKGROUND_CLOSES_PLAYER = booleanPreferencesKey("tap_background_closes_player")
        val MINI_PLAYER_SWIPE_TO_SKIP = booleanPreferencesKey("mini_player_swipe_to_skip")
        val MINI_PLAYER_PROGRESS_STYLE = stringPreferencesKey("mini_player_progress_style")
        val PLAY_PAUSE_SHAPE_STYLE = stringPreferencesKey("play_pause_shape_style")
        val PLAY_PAUSE_MATCHES_SKIP = booleanPreferencesKey("play_pause_matches_skip")
        val SHOW_REMAINING_TIME = booleanPreferencesKey("show_remaining_time")
        val COVER_DOUBLE_TAP_SEEK = booleanPreferencesKey("cover_double_tap_seek")
        /** Comma-separated [PlayerToolbarButton.storageKey]s in display order. */
        val PLAYER_TOOLBAR_BUTTONS = stringPreferencesKey("player_toolbar_buttons")
        val AUTOPLAY_ON_SKIP = booleanPreferencesKey("autoplay_on_skip")
        val CIRCULAR_QUEUE_PLAYBACK = booleanPreferencesKey("circular_queue_playback")
        val KEEP_PLAYING_SIMILAR_SONGS = booleanPreferencesKey("keep_playing_similar_songs")
        val SETTINGS_SEARCH_HISTORY = stringPreferencesKey("settings_search_history")
        val PREVIOUS_BUTTON_BEHAVIOR = stringPreferencesKey("previous_button_behavior")
        val CHAPTER_SKIP_ENABLED = booleanPreferencesKey("chapter_skip_enabled")
        val SWIPE_TO_QUEUE_ACTION = stringPreferencesKey("swipe_to_queue_action")
        val SONG_TAP_ACTION = stringPreferencesKey("song_tap_action")
        val SONG_MENU = stringPreferencesKey("song_menu")
        val HAPTICS_ENABLED = booleanPreferencesKey("haptics_enabled")
        val ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED =
            booleanPreferencesKey("advanced_performance_diagnostics_enabled")
        val ADVANCED_PERFORMANCE_DIAGNOSTICS_STARTED_AT =
            longPreferencesKey("advanced_performance_diagnostics_started_at_epoch_ms")
        val ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT =
            longPreferencesKey("advanced_performance_diagnostics_expires_at_epoch_ms")
        val IMMERSIVE_LYRICS_ENABLED = booleanPreferencesKey("immersive_lyrics_enabled")
        val IMMERSIVE_LYRICS_TIMEOUT = longPreferencesKey("immersive_lyrics_timeout")
        val USE_ANIMATED_LYRICS = booleanPreferencesKey("use_animated_lyrics")
        val ANIMATED_LYRICS_BLUR_ENABLED = booleanPreferencesKey("animated_lyrics_blur_enabled")
        val ANIMATED_LYRICS_BLUR_STRENGTH = androidx.datastore.preferences.core.floatPreferencesKey("animated_lyrics_blur_strength")

        val IS_GENRE_GRID_VIEW = booleanPreferencesKey("is_genre_grid_view")

        val IS_ALBUMS_LIST_VIEW = booleanPreferencesKey("is_albums_list_view")
        val ALBUM_CARD_STYLE = stringPreferencesKey("album_card_style")
        val IS_PLAYLISTS_GRID_VIEW = booleanPreferencesKey("is_playlists_grid_view")
        val IS_PLAYLISTS_GRID_COMPACT = booleanPreferencesKey("is_playlists_grid_compact")
        val IS_PLAYLIST_PICKER_GRID_VIEW = booleanPreferencesKey("is_playlist_picker_grid_view")
        val SHOW_SCROLLBAR = booleanPreferencesKey("show_scrollbar")

        val COLLAGE_PATTERN = stringPreferencesKey("collage_pattern")
        val COLLAGE_AUTO_ROTATE = booleanPreferencesKey("collage_auto_rotate")
        val COLLAGE_MOTION = stringPreferencesKey("collage_motion")
        val COLLAGE_SPACING = stringPreferencesKey("collage_spacing")
        val COLLAGE_LAST_ROTATION_PATTERN = stringPreferencesKey("collage_last_rotation_pattern")
        val SIDEBAR_SHORTCUTS = stringSetPreferencesKey("sidebar_shortcuts")

        val MOVED_PLAYLIST_IDS = stringPreferencesKey("moved_playlist_ids")
        val LAST_PLAYLIST_ID = stringPreferencesKey("last_playlist_id")
        val LAST_PLAYLIST_NAME = stringPreferencesKey("last_playlist_name")

        val MIN_SONG_DURATION = intPreferencesKey("min_song_duration_ms")

        val MIN_TRACKS_PER_ALBUM = intPreferencesKey("min_tracks_per_album")
        val MIN_TRACKS_PER_ARTIST = intPreferencesKey("min_tracks_per_artist")

        val REPLAYGAIN_ENABLED = booleanPreferencesKey("replaygain_enabled")
        val REPLAYGAIN_USE_ALBUM_GAIN = booleanPreferencesKey("replaygain_use_album_gain")
        val LOUDNESS_ANALYSIS_ENABLED = booleanPreferencesKey("loudness_analysis_enabled")
        val SKIP_SILENCE_ENABLED = booleanPreferencesKey("skip_silence_enabled")
        val RHYTHM_HAPTICS_ENABLED = booleanPreferencesKey("rhythm_haptics_enabled")

        val UPDATE_CHANNEL = stringPreferencesKey("update_channel")
        val UPDATE_AUTO_CHECK = booleanPreferencesKey("update_auto_check")
        val UPDATE_LAST_NOTIFIED_VERSION = stringPreferencesKey("update_last_notified_version")
        val LAST_OPENED_VERSION_CODE = intPreferencesKey("last_opened_version_code")
        val SETTINGS_RESET_NOTICE = booleanPreferencesKey("settings_reset_notice")
    }

    /** Null until the user picks a channel; the updater then follows the installed build. */
    val updateChannelFlow: Flow<UpdateChannel?> = dataStore.data.map { preferences ->
        UpdateChannel.fromStorageKey(preferences[PreferencesKeys.UPDATE_CHANNEL])
    }.distinctUntilChanged()

    suspend fun setUpdateChannel(channel: UpdateChannel) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.UPDATE_CHANNEL] = channel.storageKey }
    }

    val updateAutoCheckFlow: Flow<Boolean?> = dataStore.data.map { preferences ->
        preferences[PreferencesKeys.UPDATE_AUTO_CHECK]
    }.distinctUntilChanged()

    suspend fun setUpdateAutoCheck(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.UPDATE_AUTO_CHECK] = enabled }
    }

    suspend fun getLastNotifiedUpdateVersion(): String? =
        dataStore.data.first()[PreferencesKeys.UPDATE_LAST_NOTIFIED_VERSION]

    suspend fun setLastNotifiedUpdateVersion(version: String) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.UPDATE_LAST_NOTIFIED_VERSION] = version }
    }

    suspend fun consumeUpdateNotice(versionCode: Int, upgradedInstall: Boolean): Boolean {
        var shouldShow = false
        dataStore.edit { preferences ->
            val previous = preferences[PreferencesKeys.LAST_OPENED_VERSION_CODE]
            shouldShow = if (previous == null) upgradedInstall else previous < versionCode
            preferences[PreferencesKeys.LAST_OPENED_VERSION_CODE] = versionCode
        }
        return shouldShow
    }

    /** True once after a damaged settings file was replaced, see [settingsAfterDamage]. */
    suspend fun consumeSettingsResetNotice(): Boolean {
        if (dataStore.data.first()[PreferencesKeys.SETTINGS_RESET_NOTICE] != true) return false
        dataStore.edit { it.remove(PreferencesKeys.SETTINGS_RESET_NOTICE) }
        return true
    }

    val appRebrandDialogShownFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.APP_REBRAND_DIALOG_SHOWN] ?: false
            }.distinctUntilChanged()

    suspend fun setAppRebrandDialogShown(wasShown: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.APP_REBRAND_DIALOG_SHOWN] = wasShown
        }
    }

    val isCrossfadeEnabledFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.IS_CROSSFADE_ENABLED] ?: false
            }.distinctUntilChanged()

    suspend fun setCrossfadeEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IS_CROSSFADE_ENABLED] = enabled
        }
    }

    val smartCrossfadeEnabledFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.SMART_CROSSFADE_ENABLED] ?: false
            }.distinctUntilChanged()

    suspend fun setSmartCrossfadeEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SMART_CROSSFADE_ENABLED] = enabled
        }
    }

    val audioOutputModeFlow: Flow<AudioOutputMode> =
        dataStore.data.map { preferences ->
            AudioOutputMode.fromStorageKey(
                value = preferences[PreferencesKeys.AUDIO_OUTPUT_MODE],
                legacyHiFiEnabled = preferences[PreferencesKeys.HI_FI_MODE_ENABLED] ?: false
            )
        }.distinctUntilChanged()

    suspend fun setAudioOutputMode(mode: AudioOutputMode) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.AUDIO_OUTPUT_MODE] = mode.storageKey
            preferences.remove(PreferencesKeys.HI_FI_MODE_ENABLED)
        }
    }

    val backupInfoDismissedFlow: Flow<Boolean> = dataStore.data.map { preferences ->
        preferences[PreferencesKeys.BACKUP_INFO_DISMISSED] ?: false
    }.distinctUntilChanged()

    suspend fun setBackupInfoDismissed(dismissed: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.BACKUP_INFO_DISMISSED] = dismissed }
    }

    /** The last duration sleep timer the user started; the Quick Settings tile starts it again. */
    val lastSleepTimerMinutesFlow: Flow<Int?> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.LAST_SLEEP_TIMER_MINUTES]?.takeIf { it > 0 }
            }.distinctUntilChanged()

    suspend fun setLastSleepTimerMinutes(minutes: Int) {
        if (minutes <= 0) return
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.LAST_SLEEP_TIMER_MINUTES] = minutes
        }
    }

    /** The sleep timer that starts with the music, valid or expired; null when none was asked for. */
    val sleepTimerRequestFlow: Flow<SleepTimerRequest?> =
            dataStore.data.map(::readSleepTimerRequest).distinctUntilChanged()

    suspend fun setSleepTimerRequest(request: SleepTimerRequest?) {
        if (request == null && sleepTimerRequestFlow.first() == null) return
        dataStore.edit { preferences ->
            if (request != null) {
                preferences[PreferencesKeys.SLEEP_TIMER_REQUEST_MINUTES] = request.minutes
                preferences[PreferencesKeys.SLEEP_TIMER_REQUEST_EXPIRES_AT] = request.expiresAtMillis
            } else {
                preferences.remove(PreferencesKeys.SLEEP_TIMER_REQUEST_MINUTES)
                preferences.remove(PreferencesKeys.SLEEP_TIMER_REQUEST_EXPIRES_AT)
            }
        }
    }

    /** Returns the request and forgets it, so that it starts one timer only. */
    suspend fun takeSleepTimerRequest(): SleepTimerRequest? =
        sleepTimerRequestFlow.first()?.also { setSleepTimerRequest(null) }

    private fun readSleepTimerRequest(preferences: Preferences): SleepTimerRequest? {
        val minutes = preferences[PreferencesKeys.SLEEP_TIMER_REQUEST_MINUTES] ?: return null
        val expiresAt = preferences[PreferencesKeys.SLEEP_TIMER_REQUEST_EXPIRES_AT] ?: return null
        return SleepTimerRequest(minutes, expiresAt)
    }

    val crossfadeDurationFlow: Flow<Int> =
            dataStore.data.map { preferences ->
                (preferences[PreferencesKeys.CROSSFADE_DURATION] ?: 2000).coerceIn(1000, 12000)
            }.distinctUntilChanged()

    suspend fun setCrossfadeDuration(duration: Int) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.CROSSFADE_DURATION] = duration.coerceIn(1000, 12000)
        }
    }

    val playPauseFadeDurationsFlow: Flow<PlayPauseFadeDurations> =
            dataStore.data.map { preferences ->
                val shared = preferences[PreferencesKeys.PLAY_PAUSE_FADE_DURATION]
                    ?: DEFAULT_PLAY_PAUSE_FADE_DURATION_MS
                PlayPauseFadeDurations(
                    playMs = sanitizePlayPauseFadeDurationMs(
                        preferences[PreferencesKeys.PLAY_FADE_DURATION] ?: shared
                    ),
                    pauseMs = sanitizePlayPauseFadeDurationMs(
                        preferences[PreferencesKeys.PAUSE_FADE_DURATION] ?: shared
                    )
                )
            }.distinctUntilChanged()

    suspend fun setPlayFadeDurationMs(durationMs: Int) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.PLAY_FADE_DURATION] = sanitizePlayPauseFadeDurationMs(durationMs)
        }
    }

    suspend fun setPauseFadeDurationMs(durationMs: Int) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.PAUSE_FADE_DURATION] = sanitizePlayPauseFadeDurationMs(durationMs)
        }
    }

    /**
     * Normalized to hundredths on read and write, so legacy noisy values such as 0.74999994f,
     * NaN or backup imports outside the range come back as a clean, supported speed.
     */
    val playbackSpeedFlow: Flow<Float> =
            dataStore.data.map { preferences ->
                PlaybackSpeedUtils.normalize(
                    preferences[PreferencesKeys.PLAYBACK_SPEED] ?: PlaybackSpeedUtils.DEFAULT_SPEED
                )
            }.distinctUntilChanged()

    suspend fun setPlaybackSpeed(speed: Float) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.PLAYBACK_SPEED] = PlaybackSpeedUtils.normalize(speed)
        }
    }

    val customGenresFlow: Flow<Set<String>> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.CUSTOM_GENRES] ?: emptySet()
        }.distinctUntilChanged()

    /** The icon chosen for each custom genre, as a key of GenreIconProvider. */
    val customGenreIconKeysFlow: Flow<Map<String, String>> =
        jsonPrefFlow(PreferencesKeys.CUSTOM_GENRE_ICON_KEYS, ::decodeGenreIconKeys)

    private fun decodeGenreIconKeys(stored: String?): Map<String, String> {
        if (stored == null) return emptyMap()
        return try {
            json.decodeFromString<Map<String, String>>(stored)
        } catch (e: Exception) {
            emptyMap()
        }
    }

    suspend fun addCustomGenre(genre: String, iconKey: String? = null) {
        dataStore.edit { preferences ->
            val currentGenres = preferences[PreferencesKeys.CUSTOM_GENRES] ?: emptySet()
            preferences[PreferencesKeys.CUSTOM_GENRES] = currentGenres + genre

            if (iconKey != null) {
                val icons = decodeGenreIconKeys(preferences[PreferencesKeys.CUSTOM_GENRE_ICON_KEYS])
                preferences[PreferencesKeys.CUSTOM_GENRE_ICON_KEYS] = json.encodeToString(icons + (genre to iconKey))
            }
        }
    }
    val repeatModeFlow: Flow<Int> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.REPEAT_MODE] ?: Player.REPEAT_MODE_OFF
            }.distinctUntilChanged()

    suspend fun setRepeatMode(@Player.RepeatMode mode: Int) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.REPEAT_MODE] = mode }
    }

    val isShuffleOnFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.IS_SHUFFLE_ON] ?: false
            }.distinctUntilChanged()

    suspend fun setShuffleOn(on: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.IS_SHUFFLE_ON] = on }
    }

    val persistentShuffleEnabledFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.PERSISTENT_SHUFFLE_ENABLED] ?: false
            }.distinctUntilChanged()

    suspend fun setPersistentShuffleEnabled(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.PERSISTENT_SHUFFLE_ENABLED] = enabled }
    }

    val shuffleModeFlow: Flow<ShuffleMode> =
            dataStore.data.map { preferences ->
                ShuffleMode.fromStorageKey(preferences[PreferencesKeys.SHUFFLE_MODE])
            }.distinctUntilChanged()

    suspend fun setShuffleMode(mode: ShuffleMode) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.SHUFFLE_MODE] = mode.storageKey }
    }

    /** Shuffle rule: liked songs come up earlier more often. */
    val shuffleFavorLikedFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.SHUFFLE_FAVOR_LIKED] ?: false
            }.distinctUntilChanged()

    suspend fun setShuffleFavorLiked(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.SHUFFLE_FAVOR_LIKED] = enabled }
    }

    /** Shuffle rule: the same artist does not play twice in a row where possible. */
    val shuffleSpreadArtistsFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.SHUFFLE_SPREAD_ARTISTS] ?: false
            }.distinctUntilChanged()

    suspend fun setShuffleSpreadArtists(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.SHUFFLE_SPREAD_ARTISTS] = enabled }
    }

    /** Whether automation apps (Tasker, Automate, MacroDroid) may control playback by intent. */
    val allowAutomationAppsFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.ALLOW_AUTOMATION_APPS] ?: false
            }.distinctUntilChanged()

    suspend fun setAllowAutomationApps(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.ALLOW_AUTOMATION_APPS] = enabled }
    }

    /** Whether playing a search result queues the rest of the library after the results. */
    val searchContinuousPlaybackFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.SEARCH_CONTINUOUS_PLAYBACK] ?: false
            }.distinctUntilChanged()

    suspend fun setSearchContinuousPlayback(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.SEARCH_CONTINUOUS_PLAYBACK] = enabled }
    }

    suspend fun getPlaybackQueueSnapshotOnce(): PlaybackQueueSnapshot? =
        getLastPlaybackQueueSnapshotOnce()?.takeUnless { it.isClosed }

    /** The saved queue even if the user closed it, for a request to play the last one. */
    suspend fun getLastPlaybackQueueSnapshotOnce(): PlaybackQueueSnapshot? = playbackQueueSnapshotStore?.load()

    /** Saves the playback queue; null forgets it. Cheap while the songs stay the same. */
    suspend fun setPlaybackQueueSnapshot(snapshot: PlaybackQueueSnapshot?) {
        playbackQueueSnapshotStore?.save(snapshot)
    }

    /** Replaces the saved playback queue, if there is one, in one step; null forgets it. */
    suspend fun updatePlaybackQueueSnapshot(transform: (PlaybackQueueSnapshot) -> PlaybackQueueSnapshot?) {
        playbackQueueSnapshotStore?.update(transform)
    }

    val artistDelimitersFlow: Flow<List<String>> =
            dataStore.data
                .map { it[PreferencesKeys.ARTIST_DELIMITERS] to it[PreferencesKeys.ARTIST_DELIMITERS_FINAL] }
                .distinctUntilChanged()
                .map { (raw, isFinal) ->
                    decodeArtistDelimiters(raw, isFinal, DEFAULT_ARTIST_DELIMITERS, LEGACY_ARTIST_DELIMITERS)
                }
                .distinctUntilChanged()

    suspend fun setArtistDelimiters(delimiters: List<String>) = updateArtistDelimiters { delimiters }

    /** Changes the stored list in one step, so that quick changes add up. An empty result is ignored. */
    suspend fun updateArtistDelimiters(change: (List<String>) -> List<String>) {
        dataStore.edit { preferences ->
            val delimiters = change(preferences.artistSettings().delimiters)
            if (delimiters.isEmpty()) return@edit
            preferences[PreferencesKeys.ARTIST_DELIMITERS] = json.encodeToString(delimiters)
            preferences[PreferencesKeys.ARTIST_DELIMITERS_FINAL] = true
            preferences[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] = true
        }
    }

    suspend fun resetArtistDelimitersToDefault() {
        setArtistDelimiters(DEFAULT_ARTIST_DELIMITERS)
    }

    val artistWordDelimitersFlow: Flow<List<String>> =
        dataStore.data
            .map { it[PreferencesKeys.ARTIST_WORD_DELIMITERS] to it[PreferencesKeys.ARTIST_WORD_DELIMITERS_FINAL] }
            .distinctUntilChanged()
            .map { (raw, isFinal) ->
                decodeArtistDelimiters(raw, isFinal, DEFAULT_ARTIST_WORD_DELIMITERS, LEGACY_ARTIST_WORD_DELIMITERS)
            }
            .distinctUntilChanged()

    /**
     * Earlier versions also saved their default list, so a stored copy of it follows the current
     * default, unless the list was saved since ([isFinal]): then the user picked exactly that.
     */
    private fun decodeArtistDelimiters(
        stored: String?,
        isFinal: Boolean?,
        default: List<String>,
        legacyDefault: List<String>
    ): List<String> {
        val saved = stored?.let {
            try {
                json.decodeFromString<List<String>>(it)
            } catch (e: Exception) {
                null
            }
        } ?: return default
        return if (isFinal != true && saved.toSet() == legacyDefault.toSet()) default else saved
    }

    suspend fun setArtistWordDelimiters(delimiters: List<String>) = updateArtistWordDelimiters { delimiters }

    /** Like [updateArtistDelimiters], but the list may become empty. */
    suspend fun updateArtistWordDelimiters(change: (List<String>) -> List<String>) {
        dataStore.edit { preferences ->
            val delimiters = change(preferences.artistSettings().wordDelimiters)
            preferences[PreferencesKeys.ARTIST_WORD_DELIMITERS] = json.encodeToString(delimiters)
            preferences[PreferencesKeys.ARTIST_WORD_DELIMITERS_FINAL] = true
            preferences[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] = true
        }
    }

    suspend fun resetArtistWordDelimitersToDefault() {
        setArtistWordDelimiters(DEFAULT_ARTIST_WORD_DELIMITERS)
    }

    val extractArtistsFromTitleFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.EXTRACT_ARTISTS_FROM_TITLE] ?: true
        }.distinctUntilChanged()

    suspend fun setExtractArtistsFromTitle(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.EXTRACT_ARTISTS_FROM_TITLE] = enabled
            preferences[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] = true
        }
    }

    val groupByAlbumArtistFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.GROUP_BY_ALBUM_ARTIST] ?: true
            }.distinctUntilChanged()

    suspend fun setGroupByAlbumArtist(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.GROUP_BY_ALBUM_ARTIST] = enabled
            preferences[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] = true
        }
    }

    /** Display-only: the artist page reads it when it opens, so no rescan is needed. */
    val artistAlbumsCollapsedByDefaultFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.ARTIST_ALBUMS_COLLAPSED_BY_DEFAULT] ?: false
            }.distinctUntilChanged()

    suspend fun setArtistAlbumsCollapsedByDefault(collapsed: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ARTIST_ALBUMS_COLLAPSED_BY_DEFAULT] = collapsed
        }
    }

    /**
     * True after an artist setting changed, and once for a library indexed by an older artist
     * parser, so the next sync re-reads the tags with the current rules.
     */
    val artistSettingsRescanRequiredFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                (preferences[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] ?: false) ||
                    ((preferences[PreferencesKeys.ARTIST_PARSING_VERSION] ?: 0) < ARTIST_PARSING_VERSION &&
                        (preferences[PreferencesKeys.LAST_SYNC_TIMESTAMP] ?: 0L) > 0L)
            }.distinctUntilChanged()

    internal suspend fun getArtistSettings(): ArtistSettings = dataStore.data.first().artistSettings()

    private fun Preferences.artistSettings() = ArtistSettings(
        delimiters = decodeArtistDelimiters(
            this[PreferencesKeys.ARTIST_DELIMITERS],
            this[PreferencesKeys.ARTIST_DELIMITERS_FINAL],
            DEFAULT_ARTIST_DELIMITERS,
            LEGACY_ARTIST_DELIMITERS
        ),
        wordDelimiters = decodeArtistDelimiters(
            this[PreferencesKeys.ARTIST_WORD_DELIMITERS],
            this[PreferencesKeys.ARTIST_WORD_DELIMITERS_FINAL],
            DEFAULT_ARTIST_WORD_DELIMITERS,
            LEGACY_ARTIST_WORD_DELIMITERS
        ),
        extractFromTitle = this[PreferencesKeys.EXTRACT_ARTISTS_FROM_TITLE] ?: true,
        groupByAlbumArtist = this[PreferencesKeys.GROUP_BY_ALBUM_ARTIST] ?: true
    )

    /**
     * Records that the whole library was scanned with [applied]. A scan reads the settings once
     * when it starts, so a setting changed in the meantime still needs a rescan.
     */
    internal suspend fun markArtistSettingsApplied(applied: ArtistSettings) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] = preferences.artistSettings() != applied
            preferences[PreferencesKeys.ARTIST_PARSING_VERSION] = ARTIST_PARSING_VERSION
        }
    }

    /**
     * Makes the next sync scan the library again if the artist settings are no longer the ones in
     * [before]. For a restored backup, which writes settings without going through their setters.
     */
    internal suspend fun requestRescanIfArtistSettingsChanged(before: ArtistSettings) {
        dataStore.orThrow.edit { preferences ->
            // A library that was never synced gets its first full scan with these settings anyway.
            if (
                preferences.artistSettings() != before &&
                (preferences[PreferencesKeys.LAST_SYNC_TIMESTAMP] ?: 0L) > 0L
            ) {
                preferences[PreferencesKeys.ARTIST_SETTINGS_RESCAN_REQUIRED] = true
            }
        }
    }

    val lastSyncTimestampFlow: Flow<Long> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.LAST_SYNC_TIMESTAMP] ?: 0L
            }.distinctUntilChanged()

    suspend fun getLastSyncTimestamp(): Long {
        return lastSyncTimestampFlow.first()
    }

    /**
     * Version of the metadata text repair the stored library was synced with. Bumping
     * `SyncWorker.CURRENT_METADATA_CHARSET_REPAIR_VERSION` makes the next sync re-check every
     * song once.
     */
    suspend fun getMetadataCharsetRepairVersion(): Int =
        dataStore.data.first()[PreferencesKeys.METADATA_CHARSET_REPAIR_VERSION] ?: 0

    suspend fun setMetadataCharsetRepairVersion(version: Int) {
        dataStore.edit { it[PreferencesKeys.METADATA_CHARSET_REPAIR_VERSION] = version }
    }

    suspend fun getEmbeddedTagScanVersion(): Int =
        dataStore.data.first()[PreferencesKeys.EMBEDDED_TAG_SCAN_VERSION] ?: 0

    suspend fun setEmbeddedTagScanVersion(version: Int) {
        dataStore.edit { it[PreferencesKeys.EMBEDDED_TAG_SCAN_VERSION] = version }
    }

    suspend fun setLastSyncTimestamp(timestamp: Long) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.LAST_SYNC_TIMESTAMP] = timestamp
        }
    }

    /**
     * Lyrics sync offset per song in milliseconds.
     * Stored as a JSON map: { "songId": offsetMs, ... }
     * Positive values = lyrics appear later (use when lyrics are ahead of audio)
     * Negative values = lyrics appear earlier (use when lyrics are behind audio)
     */
    private val lyricsSyncOffsetsFlow: Flow<Map<String, Int>> =
            jsonPrefFlow(PreferencesKeys.LYRICS_SYNC_OFFSETS) { jsonString ->
                jsonString?.let {
                    try {
                        json.decodeFromString<Map<String, Int>>(it)
                    } catch (e: Exception) {
                        emptyMap()
                    }
                } ?: emptyMap()
            }

    fun getLyricsSyncOffsetFlow(songId: String): Flow<Int> {
        return lyricsSyncOffsetsFlow.map { offsets -> offsets[songId] ?: 0 }.distinctUntilChanged()
    }

    suspend fun getLyricsSyncOffset(songId: String): Int {
        return getLyricsSyncOffsetFlow(songId).first()
    }

    suspend fun setLyricsSyncOffset(songId: String, offsetMs: Int) {
        dataStore.edit { preferences ->
            val currentOffsets = preferences[PreferencesKeys.LYRICS_SYNC_OFFSETS]?.let { jsonString ->
                try {
                    json.decodeFromString<Map<String, Int>>(jsonString).toMutableMap()
                } catch (e: Exception) {
                    mutableMapOf()
                }
            } ?: mutableMapOf()

            if (offsetMs == 0) {
                currentOffsets.remove(songId)
            } else {
                currentOffsets[songId] = offsetMs
            }

            preferences[PreferencesKeys.LYRICS_SYNC_OFFSETS] = json.encodeToString(currentOffsets)
        }
    }

    suspend fun clearLyricsSyncOffsets() {
        dataStore.edit { preferences -> preferences.remove(PreferencesKeys.LYRICS_SYNC_OFFSETS) }
    }

    suspend fun getLyricsSyncOffsets(): Map<String, Int> = lyricsSyncOffsetsFlow.first()

    /** Sets [offsets], by song id, for the songs that have none. */
    suspend fun addLyricsSyncOffsets(offsets: Map<String, Int>) {
        dataStore.orThrow.edit { preferences ->
            val current = preferences[PreferencesKeys.LYRICS_SYNC_OFFSETS]
                ?.let { raw -> runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrNull() }
                .orEmpty()
            preferences[PreferencesKeys.LYRICS_SYNC_OFFSETS] = json.encodeToString(offsets + current)
        }
    }

    /**
     * Gives lyrics offsets, pins and saved mixes the new ids of their songs. [batches] are all
     * moves that are still noted; those that were applied here before are skipped.
     */
    suspend fun moveSongIds(batches: List<SongIdMoveBatch>) {
        dataStore.orThrow.edit { preferences ->
            val applied = preferences[PreferencesKeys.APPLIED_SONG_ID_MOVES].orEmpty()
            batches.filter { it.key !in applied }.forEach { batch ->
                preferences[PreferencesKeys.LYRICS_SYNC_OFFSETS]
                    ?.let { raw -> runCatching { json.decodeFromString<Map<String, Int>>(raw) }.getOrNull() }
                    ?.let { offsets ->
                        // A song that already had an offset under its new id keeps that one.
                        val (moved, kept) = offsets.entries.partition { it.key in batch.oldIds }
                        preferences[PreferencesKeys.LYRICS_SYNC_OFFSETS] = json.encodeToString(
                            moved.associate { batch.newIdOf(it.key) to it.value } + kept.associate { it.key to it.value }
                        )
                    }
                preferences.editHomePins { pins ->
                    if (pins.none { it is HomePin.Song && it.id in batch.oldIds }) return@editHomePins pins
                    pins.map { if (it is HomePin.Song) HomePin.Song(batch.newIdOf(it.id)) else it }.distinct()
                }
                listOf(PreferencesKeys.DAILY_MIX_SONG_IDS, PreferencesKeys.YOUR_MIX_SONG_IDS).forEach { key ->
                    preferences[key]
                        ?.let { raw -> runCatching { json.decodeFromString<List<String>>(raw) }.getOrNull() }
                        ?.let { ids -> preferences[key] = json.encodeToString(ids.map { batch.newIdOf(it) }.distinct()) }
                }
            }
            preferences[PreferencesKeys.APPLIED_SONG_ID_MOVES] = batches.mapTo(HashSet()) { it.key }
        }
    }

    val lyricsSourcePreferenceFlow: Flow<LyricsSourcePreference> =
            dataStore.data.map { preferences ->
                LyricsSourcePreference.fromName(preferences[PreferencesKeys.LYRICS_SOURCE_PREFERENCE])
            }.distinctUntilChanged()

    suspend fun setLyricsSourcePreference(preference: LyricsSourcePreference) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.LYRICS_SOURCE_PREFERENCE] = preference.name
        }
    }

    /** What to do when a song's embedded lyrics exist but cannot be read. Asked once, then kept. */
    val embeddedLyricsFallbackPolicyFlow: Flow<EmbeddedLyricsFallbackPolicy> =
            dataStore.data.map { preferences ->
                EmbeddedLyricsFallbackPolicy.fromName(preferences[PreferencesKeys.EMBEDDED_LYRICS_FALLBACK_POLICY])
            }.distinctUntilChanged()

    suspend fun getEmbeddedLyricsFallbackPolicy(): EmbeddedLyricsFallbackPolicy =
        embeddedLyricsFallbackPolicyFlow.first()

    suspend fun setEmbeddedLyricsFallbackPolicy(policy: EmbeddedLyricsFallbackPolicy) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.EMBEDDED_LYRICS_FALLBACK_POLICY] = policy.name
        }
    }

    val externalLyricsEnabledFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.EXTERNAL_LYRICS_ENABLED] ?: false
            }.distinctUntilChanged()

    suspend fun setExternalLyricsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.EXTERNAL_LYRICS_ENABLED] = enabled
            if (!enabled && preferences[PreferencesKeys.LYRICS_SOURCE_PREFERENCE] == LyricsSourcePreference.API_FIRST.name) {
                preferences[PreferencesKeys.LYRICS_SOURCE_PREFERENCE] = LyricsSourcePreference.EMBEDDED_FIRST.name
            }
        }
    }

    val externalArtistImagesEnabledFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.EXTERNAL_ARTIST_IMAGES_ENABLED] ?: false
            }.distinctUntilChanged()

    suspend fun setExternalArtistImagesEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.EXTERNAL_ARTIST_IMAGES_ENABLED] = enabled
        }
    }

    val autoScanLrcFilesFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.AUTO_SCAN_LRC_FILES] ?: false
            }.distinctUntilChanged()

    suspend fun setAutoScanLrcFiles(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.AUTO_SCAN_LRC_FILES] = enabled
        }
    }

    val immersiveLyricsEnabledFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.IMMERSIVE_LYRICS_ENABLED] ?: false
            }.distinctUntilChanged()

    val immersiveLyricsTimeoutFlow: Flow<Long> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.IMMERSIVE_LYRICS_TIMEOUT] ?: 4000L
            }.distinctUntilChanged()

    suspend fun setImmersiveLyricsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IMMERSIVE_LYRICS_ENABLED] = enabled
        }
    }

    suspend fun setImmersiveLyricsTimeout(timeout: Long) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IMMERSIVE_LYRICS_TIMEOUT] = timeout
        }
    }

    val globalTransitionSettingsFlow: Flow<TransitionSettings> =
            dataStore.data
                .map { preferences ->
                    val duration = (preferences[PreferencesKeys.CROSSFADE_DURATION] ?: 2000).coerceIn(1000, 12000)
                    duration to preferences[PreferencesKeys.GLOBAL_TRANSITION_SETTINGS]
                }
                .distinctUntilChanged()
                .map { (duration, jsonString) ->
                    val settings = jsonString?.let {
                        try {
                            json.decodeFromString<TransitionSettings>(it)
                        } catch (e: Exception) {
                            TransitionSettings()
                        }
                    } ?: TransitionSettings()
                    settings.copy(durationMs = duration)
                }
                .distinctUntilChanged()

    suspend fun saveGlobalTransitionSettings(settings: TransitionSettings) {
        dataStore.edit { preferences ->
            val jsonString = json.encodeToString(settings)
            preferences[PreferencesKeys.GLOBAL_TRANSITION_SETTINGS] = jsonString
        }
    }

    val homePinsFlow: Flow<List<HomePin>> = jsonPrefFlow(PreferencesKeys.HOME_PINS, ::decodeHomePins)

    private fun decodeHomePins(raw: String?): List<HomePin> = try {
        if (raw == null) emptyList() else json.decodeFromString<List<HomePin>>(raw)
    } catch (_: SerializationException) {
        emptyList()
    }

    private inline fun MutablePreferences.editHomePins(change: (List<HomePin>) -> List<HomePin>) {
        val pins = decodeHomePins(this[PreferencesKeys.HOME_PINS])
        val changed = change(pins)
        when {
            changed == pins -> return
            changed.isEmpty() -> remove(PreferencesKeys.HOME_PINS)
            else -> this[PreferencesKeys.HOME_PINS] = json.encodeToString(changed)
        }
    }

    suspend fun setHomePinned(pin: HomePin, pinned: Boolean) {
        dataStore.edit { preferences ->
            preferences.editHomePins { pins ->
                when {
                    !pinned -> pins - pin
                    pin in pins -> pins
                    else -> pins + pin
                }
            }
        }
    }

    /** When an album disappears during regrouping, its pin follows the albums its songs moved to. */
    suspend fun movePinnedAlbums(newIds: Map<Long, Set<Long>>) {
        dataStore.edit { preferences ->
            preferences.editHomePins { pins ->
                if (pins.none { it is HomePin.Album && it.id in newIds }) return@editHomePins pins
                buildSet {
                    for (pin in pins) {
                        val replacements = if (pin is HomePin.Album) newIds[pin.id] else null
                        if (replacements == null) add(pin) else replacements.mapTo(this, HomePin::Album)
                    }
                }.toList()
            }
        }
    }

    val dailyMixSongIdsFlow: Flow<List<String>> =
            jsonPrefFlow(PreferencesKeys.DAILY_MIX_SONG_IDS) { jsonString ->
                if (jsonString != null) {
                    try {
                        json.decodeFromString<List<String>>(jsonString)
                    } catch (e: Exception) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            }

    suspend fun saveDailyMixSongIds(songIds: List<String>) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.DAILY_MIX_SONG_IDS] = json.encodeToString(songIds)
        }
    }

    val yourMixSongIdsFlow: Flow<List<String>> =
            jsonPrefFlow(PreferencesKeys.YOUR_MIX_SONG_IDS) { jsonString ->
                if (jsonString != null) {
                    try {
                        json.decodeFromString<List<String>>(jsonString)
                    } catch (e: Exception) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
            }

    suspend fun saveYourMixSongIds(songIds: List<String>) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.YOUR_MIX_SONG_IDS] = json.encodeToString(songIds)
        }
    }

    val isGenreGridViewFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.IS_GENRE_GRID_VIEW] ?: true
        }.distinctUntilChanged()

    suspend fun setGenreGridView(isGrid: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IS_GENRE_GRID_VIEW] = isGrid
        }
    }

    val isAlbumsListViewFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.IS_ALBUMS_LIST_VIEW] ?: false
        }.distinctUntilChanged()

    suspend fun setAlbumsListView(isList: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IS_ALBUMS_LIST_VIEW] = isList
        }
    }

    val albumCardStyleFlow: Flow<AlbumCardStyle> =
        dataStore.data.map { preferences ->
            AlbumCardStyle.fromStorageKey(preferences[PreferencesKeys.ALBUM_CARD_STYLE])
        }.distinctUntilChanged()

    suspend fun setAlbumCardStyle(style: AlbumCardStyle) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ALBUM_CARD_STYLE] = style.storageKey
        }
    }

    /** Grid layout for the Playlists tab and the Folders tab's playlist view. */
    val isPlaylistsGridViewFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.IS_PLAYLISTS_GRID_VIEW] ?: false
        }.distinctUntilChanged()

    suspend fun setPlaylistsGridView(isGrid: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IS_PLAYLISTS_GRID_VIEW] = isGrid
        }
    }

    /** Smaller cards, more of them in a row, wherever playlists are shown as a grid. */
    val isPlaylistsGridCompactFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.IS_PLAYLISTS_GRID_COMPACT] ?: false
        }.distinctUntilChanged()

    suspend fun setPlaylistsGridCompact(isCompact: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IS_PLAYLISTS_GRID_COMPACT] = isCompact
        }
    }

    /** Grid layout for the sheet that adds songs to playlists. */
    val isPlaylistPickerGridViewFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.IS_PLAYLIST_PICKER_GRID_VIEW] ?: false
        }.distinctUntilChanged()

    suspend fun setPlaylistPickerGridView(isGrid: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IS_PLAYLIST_PICKER_GRID_VIEW] = isGrid
        }
    }

    val showScrollbarFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.SHOW_SCROLLBAR] ?: true
        }.distinctUntilChanged()

    suspend fun setShowScrollbar(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_SCROLLBAR] = enabled
        }
    }

    val sidebarShortcutsFlow: Flow<Set<String>> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.SIDEBAR_SHORTCUTS] ?: SidebarShortcutKeys.DEFAULT
        }.distinctUntilChanged()

    suspend fun setSidebarShortcuts(shortcuts: Set<String>) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SIDEBAR_SHORTCUTS] = shortcuts
        }
    }

    val lastDailyMixUpdateFlow: Flow<Long> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.LAST_DAILY_MIX_UPDATE] ?: 0L
            }.distinctUntilChanged()

    suspend fun saveLastDailyMixUpdateTimestamp(timestamp: Long) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.LAST_DAILY_MIX_UPDATE] = timestamp
        }
    }

    /** When the user last replaced the Daily Mix (e.g. with a Smart Mix), or 0 if never. */
    val dailyMixReplacedAtFlow: Flow<Long> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.DAILY_MIX_REPLACED_AT] ?: 0L
            }.distinctUntilChanged()

    suspend fun saveDailyMixReplacedAt(timestamp: Long) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.DAILY_MIX_REPLACED_AT] = timestamp
        }
    }

    /** Minimum song duration in milliseconds. Default 10000ms (10 seconds). */
    val minSongDurationFlow: Flow<Int> =
        dataStore.data.map { preferences ->
            (preferences[PreferencesKeys.MIN_SONG_DURATION] ?: 10000).coerceIn(0, 120000)
        }.distinctUntilChanged()

    suspend fun setMinSongDuration(durationMs: Int) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.MIN_SONG_DURATION] = durationMs.coerceIn(0, 120000)
        }
    }

    suspend fun getMinSongDuration(): Int {
        return minSongDurationFlow.first()
    }

    val minTracksPerAlbumFlow: Flow<Int> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.MIN_TRACKS_PER_ALBUM] ?: 1
        }.distinctUntilChanged()

    suspend fun setMinTracksPerAlbum(minTracks: Int) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.MIN_TRACKS_PER_ALBUM] = minTracks
        }
    }

    val groupLocalAlbumsByTitleFlow: Flow<Boolean> = dataStore.data.map {
        it[PreferencesKeys.GROUP_LOCAL_ALBUMS_BY_TITLE] ?: false
    }.distinctUntilChanged()

    suspend fun setGroupLocalAlbumsByTitle(enabled: Boolean) {
        dataStore.edit { preferences ->
            if (enabled == (preferences[PreferencesKeys.GROUP_LOCAL_ALBUMS_BY_TITLE] ?: false)) {
                return@edit
            }
            preferences[PreferencesKeys.GROUP_LOCAL_ALBUMS_BY_TITLE] = enabled
            preferences[PreferencesKeys.LOCAL_ALBUM_GROUPING_REVISION] =
                (preferences[PreferencesKeys.LOCAL_ALBUM_GROUPING_REVISION] ?: 0L) + 1L
        }
    }

    internal suspend fun getLocalAlbumGroupingSettings(): LocalAlbumGroupingSettings =
        dataStore.data.first().let { preferences ->
            val byTitle = preferences[PreferencesKeys.GROUP_LOCAL_ALBUMS_BY_TITLE] ?: false
            val revision = preferences[PreferencesKeys.LOCAL_ALBUM_GROUPING_REVISION] ?: 0L
            val indexVersion = "$byTitle:$revision"
            LocalAlbumGroupingSettings(
                byTitle = byTitle,
                indexVersion = indexVersion,
                requiresReindex = indexVersion !=
                    (preferences[PreferencesKeys.APPLIED_LOCAL_ALBUM_GROUPING_VERSION] ?: "false:0")
            )
        }

    internal suspend fun markLocalAlbumGroupingApplied(indexVersion: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.APPLIED_LOCAL_ALBUM_GROUPING_VERSION] = indexVersion
        }
    }

    val minTracksPerArtistFlow: Flow<Int> =
        dataStore.data.map { preferences ->
            (preferences[PreferencesKeys.MIN_TRACKS_PER_ARTIST] ?: 1).coerceIn(1, 5)
        }.distinctUntilChanged()

    suspend fun setMinTracksPerArtist(minTracks: Int) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.MIN_TRACKS_PER_ARTIST] = minTracks.coerceIn(1, 5)
        }
    }

    val replayGainEnabledFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.REPLAYGAIN_ENABLED] ?: false
        }.distinctUntilChanged()

    val replayGainUseAlbumGainFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.REPLAYGAIN_USE_ALBUM_GAIN] ?: false
        }.distinctUntilChanged()

    suspend fun setReplayGainEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.REPLAYGAIN_ENABLED] = enabled
        }
    }

    suspend fun setReplayGainUseAlbumGain(useAlbumGain: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.REPLAYGAIN_USE_ALBUM_GAIN] = useAlbumGain
        }
    }

    /** Measure the loudness of songs without ReplayGain tags in the background and use it as their gain. */
    val loudnessAnalysisEnabledFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.LOUDNESS_ANALYSIS_ENABLED] ?: false
        }.distinctUntilChanged()

    suspend fun setLoudnessAnalysisEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.LOUDNESS_ANALYSIS_ENABLED] = enabled
        }
    }

    val skipSilenceEnabledFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.SKIP_SILENCE_ENABLED] ?: false
        }.distinctUntilChanged()

    suspend fun setSkipSilenceEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SKIP_SILENCE_ENABLED] = enabled
        }
    }

    /** Vibrate along with the music (Android 12+ devices with haptic-coupled audio). */
    val rhythmHapticsEnabledFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.RHYTHM_HAPTICS_ENABLED] ?: false
        }.distinctUntilChanged()

    suspend fun setRhythmHapticsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.RHYTHM_HAPTICS_ENABLED] = enabled
        }
    }

    val allowedDirectoriesFlow: Flow<Set<String>> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.ALLOWED_DIRECTORIES] ?: emptySet()
            }.distinctUntilChanged()

    val blockedDirectoriesFlow: Flow<Set<String>> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.BLOCKED_DIRECTORIES] ?: emptySet()
            }.distinctUntilChanged()

    val initialSetupDoneFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.INITIAL_SETUP_DONE] ?: false
            }.distinctUntilChanged()

    val keepPlayingInBackgroundFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.KEEP_PLAYING_IN_BACKGROUND] ?: true
            }.distinctUntilChanged()

    val keepScreenAwakeWhilePlayingFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.KEEP_SCREEN_AWAKE_WHILE_PLAYING] ?: false
            }.distinctUntilChanged()

    val resumeOnHeadsetReconnectFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.RESUME_ON_HEADSET_RECONNECT] ?: false
            }.distinctUntilChanged()

    val bluetoothAutoPlayFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.BLUETOOTH_AUTOPLAY] ?: false
            }.distinctUntilChanged()

    val bluetoothAutoPlaySourceFlow: Flow<AutoPlaySource> =
            dataStore.data.map { preferences ->
                AutoPlaySource.fromStorageKey(preferences[PreferencesKeys.BLUETOOTH_AUTOPLAY_SOURCE])
            }.distinctUntilChanged()

    val qsTilePlaySourceFlow: Flow<AutoPlaySource> =
            dataStore.data.map { preferences ->
                AutoPlaySource.fromStorageKey(preferences[PreferencesKeys.QS_TILE_PLAY_SOURCE])
            }.distinctUntilChanged()

    val showQueueHistoryFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.SHOW_QUEUE_HISTORY] ?: false
            }.distinctUntilChanged()

    suspend fun setShowQueueHistory(show: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_QUEUE_HISTORY] = show
        }
    }

    val showPlayerFileInfoFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.FULL_PLAYER_SHOW_FILE_INFO] ?: true
            }.distinctUntilChanged()

    suspend fun setShowPlayerFileInfo(show: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_SHOW_FILE_INFO] = show
        }
    }

    val fullPlayerLoadingTweaksFlow: Flow<FullPlayerLoadingTweaks> = dataStore.data
        .map { preferences ->
            val delayAlbum = preferences[PreferencesKeys.FULL_PLAYER_DELAY_ALBUM] ?: true
            val delayMetadata = preferences[PreferencesKeys.FULL_PLAYER_DELAY_METADATA] ?: true
            val delayProgress = preferences[PreferencesKeys.FULL_PLAYER_DELAY_PROGRESS] ?: true
            val delayControls = preferences[PreferencesKeys.FULL_PLAYER_DELAY_CONTROLS] ?: true

            val delayAll = delayAlbum && delayMetadata && delayProgress && delayControls

            FullPlayerLoadingTweaks(
                delayAll = delayAll,
                delayAlbumCarousel = delayAlbum,
                delaySongMetadata = delayMetadata,
                delayProgressBar = delayProgress,
                delayControls = delayControls,
                showPlaceholders = preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDERS] ?: true,
                transparentPlaceholders = preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDER_TRANSPARENT] ?: false,
                applyPlaceholdersOnClose = preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDERS_ON_CLOSE] ?: false,
                switchOnDragRelease = preferences[PreferencesKeys.FULL_PLAYER_SWITCH_ON_DRAG_RELEASE] ?: true,
                contentAppearThresholdPercent = preferences[PreferencesKeys.FULL_PLAYER_DELAY_THRESHOLD] ?: 98,
                contentCloseThresholdPercent = preferences[PreferencesKeys.FULL_PLAYER_CLOSE_THRESHOLD] ?: 0
            )
        }.distinctUntilChanged()

    val favoriteSongIdsFlow: Flow<Set<String>> =
            dataStore.data
                    .map { preferences ->
                preferences[PreferencesKeys.FAVORITE_SONG_IDS] ?: emptySet()
            }.distinctUntilChanged()

    val playlistSongOrderModesFlow: Flow<Map<String, String>> =
            jsonPrefFlow(PreferencesKeys.PLAYLIST_SONG_ORDER_MODES) { serializedModes ->
                if (serializedModes.isNullOrBlank()) {
                    emptyMap()
                } else {
                    runCatching { json.decodeFromString<Map<String, String>>(serializedModes) }
                            .getOrDefault(emptyMap())
                }
            }

    val legacyUserPlaylistsFlow: Flow<List<Playlist>> =
            jsonPrefFlow(PreferencesKeys.USER_PLAYLISTS) { jsonString ->
                if (jsonString != null) {
                    runCatching { json.decodeFromString<List<Playlist>>(jsonString) }
                        .getOrDefault(emptyList())
                } else {
                    emptyList()
                }
            }

    suspend fun getLegacyUserPlaylistsOnce(): List<Playlist> = legacyUserPlaylistsFlow.first()

    suspend fun clearLegacyUserPlaylists() {
        dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.USER_PLAYLISTS)
        }
    }

    suspend fun setPlaylistSongOrderMode(playlistId: String, modeValue: String) {
        dataStore.edit { preferences ->
            val existingModes =
                    preferences[PreferencesKeys.PLAYLIST_SONG_ORDER_MODES]?.let { raw ->
                        runCatching { json.decodeFromString<Map<String, String>>(raw) }
                                .getOrDefault(emptyMap())
                    }
                            ?: emptyMap()

            val updated = existingModes.toMutableMap()
            updated[playlistId] = modeValue

            preferences[PreferencesKeys.PLAYLIST_SONG_ORDER_MODES] = json.encodeToString(updated)
        }
    }

    suspend fun setPlaylistSongOrderModes(modes: Map<String, String>) {
        dataStore.edit { preferences ->
            if (modes.isEmpty()) {
                preferences.remove(PreferencesKeys.PLAYLIST_SONG_ORDER_MODES)
            } else {
                preferences[PreferencesKeys.PLAYLIST_SONG_ORDER_MODES] = json.encodeToString(modes)
            }
        }
    }

    /**
     * Ids of the playlists in the order the user dragged them into. It can lack playlists added
     * since and name some that aren't here now, which are back in their place when they return.
     */
    val playlistsCustomOrderFlow: Flow<List<String>> =
            jsonPrefFlow(PreferencesKeys.PLAYLISTS_CUSTOM_ORDER, ::decodePlaylistsCustomOrder)

    private fun decodePlaylistsCustomOrder(raw: String?): List<String> =
        raw?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() }.orEmpty()

    suspend fun editPlaylistsCustomOrder(change: (List<String>) -> List<String>) {
        dataStore.edit { preferences ->
            val stored = decodePlaylistsCustomOrder(preferences[PreferencesKeys.PLAYLISTS_CUSTOM_ORDER])
            val changed = change(stored)
            when {
                changed == stored -> Unit
                changed.isEmpty() -> preferences.remove(PreferencesKeys.PLAYLISTS_CUSTOM_ORDER)
                else -> preferences[PreferencesKeys.PLAYLISTS_CUSTOM_ORDER] = json.encodeToString(changed)
            }
        }
    }

    /** Old id to new id of every playlist that got another id and still exists. */
    val movedPlaylistIdsFlow: Flow<Map<String, String>> =
            jsonPrefFlow(PreferencesKeys.MOVED_PLAYLIST_IDS, ::decodeMovedPlaylistIds)

    private fun decodeMovedPlaylistIds(raw: String?): Map<String, String> =
        raw?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }.orEmpty()

    /** Forgets the old ids of the deleted playlist [playlistId]. */
    suspend fun forgetMovedPlaylist(playlistId: String) {
        dataStore.edit { preferences ->
            val moved = decodeMovedPlaylistIds(preferences[PreferencesKeys.MOVED_PLAYLIST_IDS])
            val left = moved.filterValues { it != playlistId }
            when {
                left.size == moved.size -> Unit
                left.isEmpty() -> preferences.remove(PreferencesKeys.MOVED_PLAYLIST_IDS)
                else -> preferences[PreferencesKeys.MOVED_PLAYLIST_IDS] = json.encodeToString(left)
            }
        }
    }

    /**
     * Remembers that playlist [oldId] is [newId] now, and moves its song order, its place among the
     * playlists, its Home pin and its place as the last played one.
     */
    suspend fun rekeyPlaylist(oldId: String, newId: String) {
        dataStore.edit { preferences ->
            // Ids that led to the old one lead on to the new one.
            val moved = decodeMovedPlaylistIds(preferences[PreferencesKeys.MOVED_PLAYLIST_IDS])
                .mapValues { (_, id) -> if (id == oldId) newId else id }
            preferences[PreferencesKeys.MOVED_PLAYLIST_IDS] = json.encodeToString(moved + (oldId to newId))
            val modes = preferences[PreferencesKeys.PLAYLIST_SONG_ORDER_MODES]
                ?.let { raw -> runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrNull() }
                .orEmpty()
            modes[oldId]?.let { mode ->
                preferences[PreferencesKeys.PLAYLIST_SONG_ORDER_MODES] =
                    json.encodeToString(modes - oldId + (newId to mode))
            }
            preferences.editHomePins { pins ->
                val old = HomePin.Playlist(oldId)
                if (old !in pins) return@editHomePins pins
                pins.map { if (it == old) HomePin.Playlist(newId) else it }.distinct()
            }
            val customOrder = decodePlaylistsCustomOrder(preferences[PreferencesKeys.PLAYLISTS_CUSTOM_ORDER])
            if (oldId in customOrder) {
                preferences[PreferencesKeys.PLAYLISTS_CUSTOM_ORDER] =
                    json.encodeToString(moveInCustomOrder(customOrder, oldId, newId))
            }
            if (preferences[PreferencesKeys.LAST_PLAYLIST_ID] == oldId) {
                preferences[PreferencesKeys.LAST_PLAYLIST_ID] = newId
            }
        }
    }

    suspend fun clearPlaylistSongOrderMode(playlistId: String) {
        dataStore.edit { preferences ->
            val existingModes =
                    preferences[PreferencesKeys.PLAYLIST_SONG_ORDER_MODES]?.let { raw ->
                        runCatching { json.decodeFromString<Map<String, String>>(raw) }
                                .getOrDefault(emptyMap())
                    }
                            ?: emptyMap()

            if (!existingModes.containsKey(playlistId)) return@edit

            val updated = existingModes.toMutableMap()
            updated.remove(playlistId)

            preferences[PreferencesKeys.PLAYLIST_SONG_ORDER_MODES] = json.encodeToString(updated)
        }
    }

    suspend fun updateDirectorySelections(allowedPaths: Set<String>, blockedPaths: Set<String>) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ALLOWED_DIRECTORIES] = allowedPaths
            preferences[PreferencesKeys.BLOCKED_DIRECTORIES] = blockedPaths
        }
    }

    suspend fun toggleFavoriteSong(
            songId: String,
            removing: Boolean = false
    ) {
        dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.FAVORITE_SONG_IDS] ?: emptySet()
            val contains = currentFavorites.contains(songId)

            if (contains) preferences[PreferencesKeys.FAVORITE_SONG_IDS] = currentFavorites - songId
            else {
                if (removing)
                        preferences[PreferencesKeys.FAVORITE_SONG_IDS] = currentFavorites - songId
                else preferences[PreferencesKeys.FAVORITE_SONG_IDS] = currentFavorites + songId
            }
        }
    }

    suspend fun setFavoriteSong(songId: String, isFavorite: Boolean) {
        dataStore.edit { preferences ->
            val currentFavorites = preferences[PreferencesKeys.FAVORITE_SONG_IDS] ?: emptySet()
            preferences[PreferencesKeys.FAVORITE_SONG_IDS] = if (isFavorite) {
                currentFavorites + songId
            } else {
                currentFavorites - songId
            }
        }
    }

    suspend fun clearFavoriteSongIds() {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FAVORITE_SONG_IDS] = emptySet()
        }
    }

    suspend fun setInitialSetupDone(isDone: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.INITIAL_SETUP_DONE] = isDone }
    }

    val songsSortOptionFlow: Flow<String> =
            dataStore.data.map { preferences ->
                SortOption.fromStorageKey(
                                preferences[PreferencesKeys.SONGS_SORT_OPTION],
                                SortOption.SONGS,
                                SortOption.SongTitleAZ
                        )
                        .storageKey
            }.distinctUntilChanged()

    val songsSecondarySortOptionFlow: Flow<SortOption?> =
        dataStore.data.map { preferences ->
            val key = preferences[PreferencesKeys.SONGS_SECONDARY_SORT_OPTION]
            SortOption.SONG_SECONDARY.firstOrNull { it.storageKey == key }
        }.distinctUntilChanged()

    suspend fun setSongsSecondarySortOption(option: SortOption?) {
        dataStore.edit { preferences ->
            if (option == null) {
                preferences.remove(PreferencesKeys.SONGS_SECONDARY_SORT_OPTION)
            } else {
                preferences[PreferencesKeys.SONGS_SECONDARY_SORT_OPTION] = option.storageKey
            }
        }
    }

    val albumsSortOptionFlow: Flow<String> =
            dataStore.data.map { preferences ->
                SortOption.fromStorageKey(
                                preferences[PreferencesKeys.ALBUMS_SORT_OPTION],
                                SortOption.ALBUMS,
                                SortOption.AlbumTitleAZ
                        )
                        .storageKey
            }.distinctUntilChanged()

    val artistsSortOptionFlow: Flow<String> =
            dataStore.data.map { preferences ->
                SortOption.fromStorageKey(
                                preferences[PreferencesKeys.ARTISTS_SORT_OPTION],
                                SortOption.ARTISTS,
                                SortOption.ArtistNameAZ
                        )
                        .storageKey
            }.distinctUntilChanged()

    val playlistsSortOptionFlow: Flow<String> =
            dataStore.data.map { preferences ->
                SortOption.fromStorageKey(
                                preferences[PreferencesKeys.PLAYLISTS_SORT_OPTION],
                                SortOption.PLAYLISTS,
                                SortOption.PlaylistNameAZ
                        )
                        .storageKey
            }.distinctUntilChanged()

    val foldersSortOptionFlow: Flow<String> =
            dataStore.data.map { preferences ->
                SortOption.fromStorageKey(
                                preferences[PreferencesKeys.FOLDERS_SORT_OPTION],
                                SortOption.FOLDERS,
                                SortOption.FolderNameAZ
                        )
                        .storageKey
            }.distinctUntilChanged()

    val folderSongsSortOptionFlow: Flow<String> =
            dataStore.data.map { preferences ->
                resolveFolderSongsSortOption(preferences).storageKey
            }.distinctUntilChanged()

    /**
     * Folder songs used to follow the folder sort: Name (Z-A) listed them Z-A too. Until a folder
     * songs sort is stored, that order is derived from the folder sort so updating keeps it.
     */
    private fun resolveFolderSongsSortOption(preferences: Preferences): SortOption {
        val stored = preferences[PreferencesKeys.FOLDER_SONGS_SORT_OPTION]
        if (stored != null) {
            return SortOption.fromStorageKey(
                    stored,
                    SortOption.FOLDER_SONGS,
                    SortOption.FolderSongTitleAZ
            )
        }
        val folderSort = SortOption.fromStorageKey(
                preferences[PreferencesKeys.FOLDERS_SORT_OPTION],
                SortOption.FOLDERS,
                SortOption.FolderNameAZ
        )
        return if (folderSort == SortOption.FolderNameZA) {
            SortOption.FolderSongTitleZA
        } else {
            SortOption.FolderSongTitleAZ
        }
    }

    val genresSortOptionFlow: Flow<String> =
            dataStore.data.map { preferences ->
                SortOption.fromStorageKey(
                                preferences[PreferencesKeys.GENRES_SORT_OPTION],
                                SortOption.GENRES,
                                SortOption.GenreNameAZ
                        )
                        .storageKey
            }.distinctUntilChanged()

    val likedSongsSortOptionFlow: Flow<String> =
            dataStore.data.map { preferences ->
                SortOption.fromStorageKey(
                                preferences[PreferencesKeys.LIKED_SONGS_SORT_OPTION],
                                SortOption.LIKED,
                                SortOption.LikedSongDateLiked
                        )
                        .storageKey
            }.distinctUntilChanged()

    suspend fun setSongsSortOption(optionKey: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SONGS_SORT_OPTION] = optionKey
            preferences[PreferencesKeys.SONGS_SORT_OPTION_MIGRATED] = true
        }
    }

    suspend fun setAlbumsSortOption(optionKey: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ALBUMS_SORT_OPTION] = optionKey
        }
    }

    suspend fun setArtistsSortOption(optionKey: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ARTISTS_SORT_OPTION] = optionKey
        }
    }

    suspend fun setPlaylistsSortOption(optionKey: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.PLAYLISTS_SORT_OPTION] = optionKey
        }
    }

    val playlistSearchEnabledFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.PLAYLIST_SEARCH_ENABLED] ?: true
        }
        .distinctUntilChanged()

    suspend fun setPlaylistSearchEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.PLAYLIST_SEARCH_ENABLED] = enabled
        }
    }

    suspend fun setFoldersSortOption(optionKey: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FOLDERS_SORT_OPTION] = optionKey
        }
    }

    suspend fun setFolderSongsSortOption(optionKey: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FOLDER_SONGS_SORT_OPTION] = optionKey
        }
    }

    suspend fun setGenresSortOption(optionKey: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.GENRES_SORT_OPTION] = optionKey
        }
    }

    suspend fun setLikedSongsSortOption(optionKey: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.LIKED_SONGS_SORT_OPTION] = optionKey
        }
    }

    suspend fun ensureLibrarySortDefaults() {
        // Fast read-only check so already-migrated installs skip acquiring the DataStore write
        // lock and rewriting/fsyncing the entire settings protobuf on every cold start.
        val snapshot = dataStore.data.first()
        val alreadyCanonical = (snapshot[PreferencesKeys.SONGS_SORT_OPTION_MIGRATED] == true) &&
            isCanonicalSortKey(snapshot[PreferencesKeys.SONGS_SORT_OPTION], SortOption.SONGS, SortOption.SongTitleAZ) &&
            isCanonicalSortKey(snapshot[PreferencesKeys.ALBUMS_SORT_OPTION], SortOption.ALBUMS, SortOption.AlbumTitleAZ) &&
            isCanonicalSortKey(snapshot[PreferencesKeys.ARTISTS_SORT_OPTION], SortOption.ARTISTS, SortOption.ArtistNameAZ) &&
            isCanonicalSortKey(snapshot[PreferencesKeys.PLAYLISTS_SORT_OPTION], SortOption.PLAYLISTS, SortOption.PlaylistNameAZ) &&
            isCanonicalSortKey(snapshot[PreferencesKeys.FOLDERS_SORT_OPTION], SortOption.FOLDERS, SortOption.FolderNameAZ) &&
            snapshot[PreferencesKeys.FOLDER_SONGS_SORT_OPTION] == resolveFolderSongsSortOption(snapshot).storageKey &&
            isCanonicalSortKey(snapshot[PreferencesKeys.LIKED_SONGS_SORT_OPTION], SortOption.LIKED, SortOption.LikedSongDateLiked) &&
            isCanonicalSortKey(snapshot[PreferencesKeys.GENRES_SORT_OPTION], SortOption.GENRES, SortOption.GenreNameAZ)
        if (alreadyCanonical) return

        dataStore.edit { preferences ->
            val songsMigrated = preferences[PreferencesKeys.SONGS_SORT_OPTION_MIGRATED] ?: false
            val rawSongSort = preferences[PreferencesKeys.SONGS_SORT_OPTION]
            val resolvedSongSort =
                    SortOption.fromStorageKey(rawSongSort, SortOption.SONGS, SortOption.SongTitleAZ)
            val shouldForceSongDefault =
                    !songsMigrated &&
                            (rawSongSort.isNullOrBlank() ||
                                    rawSongSort == SortOption.SongTitleZA.storageKey ||
                                    rawSongSort == SortOption.SongTitleZA.displayName)

            preferences[PreferencesKeys.SONGS_SORT_OPTION] =
                    if (shouldForceSongDefault) {
                        SortOption.SongTitleAZ.storageKey
                    } else {
                        resolvedSongSort.storageKey
                    }
            if (!songsMigrated) {
                preferences[PreferencesKeys.SONGS_SORT_OPTION_MIGRATED] = true
            }

            migrateSortPreference(
                    preferences,
                    PreferencesKeys.SONGS_SORT_OPTION,
                    SortOption.SONGS,
                    SortOption.SongTitleAZ
            )
            migrateSortPreference(
                    preferences,
                    PreferencesKeys.ALBUMS_SORT_OPTION,
                    SortOption.ALBUMS,
                    SortOption.AlbumTitleAZ
            )
            migrateSortPreference(
                    preferences,
                    PreferencesKeys.ARTISTS_SORT_OPTION,
                    SortOption.ARTISTS,
                    SortOption.ArtistNameAZ
            )
            migrateSortPreference(
                    preferences,
                    PreferencesKeys.PLAYLISTS_SORT_OPTION,
                    SortOption.PLAYLISTS,
                    SortOption.PlaylistNameAZ
            )
            migrateSortPreference(
                    preferences,
                    PreferencesKeys.FOLDERS_SORT_OPTION,
                    SortOption.FOLDERS,
                    SortOption.FolderNameAZ
            )
            // Stored once, so the folder songs sort stops following a later folder sort change.
            val folderSongsSort = resolveFolderSongsSortOption(preferences).storageKey
            if (preferences[PreferencesKeys.FOLDER_SONGS_SORT_OPTION] != folderSongsSort) {
                preferences[PreferencesKeys.FOLDER_SONGS_SORT_OPTION] = folderSongsSort
            }
            migrateSortPreference(
                    preferences,
                    PreferencesKeys.LIKED_SONGS_SORT_OPTION,
                    SortOption.LIKED,
                    SortOption.LikedSongDateLiked
            )
            migrateSortPreference(
                    preferences,
                    PreferencesKeys.GENRES_SORT_OPTION,
                    SortOption.GENRES,
                    SortOption.GenreNameAZ
            )
        }
    }

    private fun isCanonicalSortKey(
            raw: String?,
            allowed: Collection<SortOption>,
            fallback: SortOption
    ): Boolean {
        val resolved = SortOption.fromStorageKey(raw, allowed, fallback)
        return raw == resolved.storageKey
    }

    private fun migrateSortPreference(
            preferences: MutablePreferences,
            key: Preferences.Key<String>,
            allowed: Collection<SortOption>,
            fallback: SortOption
    ) {
        val resolved = SortOption.fromStorageKey(preferences[key], allowed, fallback)
        if (preferences[key] != resolved.storageKey) {
            preferences[key] = resolved.storageKey
        }
    }

    val lastLibraryTabIndexFlow: Flow<Int> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.LAST_LIBRARY_TAB_INDEX] ?: 0
            }.distinctUntilChanged()

    suspend fun saveLastLibraryTabIndex(tabIndex: Int) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.LAST_LIBRARY_TAB_INDEX] = tabIndex
        }
    }

    val lastStorageFilterFlow: Flow<StorageFilter> =
        dataStore.data.map { preferences ->
            when (preferences[PreferencesKeys.LAST_STORAGE_FILTER]) {
                "ONLINE"  -> StorageFilter.ONLINE
                "OFFLINE" -> StorageFilter.OFFLINE
                "DOWNLOADED" -> StorageFilter.DOWNLOADED
                else      -> StorageFilter.ALL
            }
        }.distinctUntilChanged()

    suspend fun saveLastStorageFilter(filter: StorageFilter) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.LAST_STORAGE_FILTER] = filter.name
        }
    }

    val mockGenresEnabledFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.MOCK_GENRES_ENABLED] ?: false
            }.distinctUntilChanged()

    suspend fun setMockGenresEnabled(enabled: Boolean) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.MOCK_GENRES_ENABLED] = enabled }
    }

    companion object {
        /**
         * What replaces a damaged settings file. The app was in use before, so the setup isn't
         * shown again.
         */
        internal fun settingsAfterDamage(): Preferences = preferencesOf(
            PreferencesKeys.INITIAL_SETUP_DONE to true,
            PreferencesKeys.SETTINGS_RESET_NOTICE to true
        )

        /** Default character delimiters for splitting multi-artist tags */
        val DEFAULT_ARTIST_DELIMITERS = listOf(";", ",", "&")
        private val LEGACY_ARTIST_DELIMITERS = listOf("/", ";", ",", "+", "&")
        /** Default word-based delimiters (matched case-insensitively with whitespace boundaries) */
        val DEFAULT_ARTIST_WORD_DELIMITERS = listOf("featuring", "feat.", "feat", "ft.", "ft", "vs.", "vs", "versus", "x")
        private val LEGACY_ARTIST_WORD_DELIMITERS = listOf("featuring", "feat.", "feat", "ft.", "ft", "vs.", "vs", "versus", "with", "prod.", "prod")
        /** Bumped when artist splitting changes, so existing libraries are re-parsed once. */
        private const val ARTIST_PARSING_VERSION = 3
        const val DEFAULT_ALBUM_ART_CACHE_LIMIT_MB = 200
        private const val FAST_FLAG_USE_FOLDER_ALBUM_ART = "use_folder_album_art"

        /**
         * Synchronous read of the folder-cover-art opt-in.
         *
         * Reads from a tiny mirrored [SharedPreferences] flag first so Coil/ContentProvider
         * calls never block on DataStore's protobuf mutex after first seed; falls back once to
         * DataStore on an unseeded install and immediately caches the value.
         */
        fun readUseFolderAlbumArtBlocking(context: Context): Boolean {
            val appCtx = context.applicationContext
            val prefs = runCatching {
                appCtx.getSharedPreferences(FAST_FLAGS_PREFS_NAME, Context.MODE_PRIVATE)
            }.getOrNull()
            if (prefs != null && prefs.contains(FAST_FLAG_USE_FOLDER_ALBUM_ART)) {
                return prefs.getBoolean(FAST_FLAG_USE_FOLDER_ALBUM_ART, false)
            }
            val value = runBlocking {
                runCatching {
                    appCtx.dataStore.data.first()[PreferencesKeys.USE_FOLDER_ALBUM_ART]
                }.getOrNull() ?: false
            }
            prefs?.edit()?.putBoolean(FAST_FLAG_USE_FOLDER_ALBUM_ART, value)?.apply()
            return value
        }
    }

    val navBarCornerRadiusFlow: Flow<Int> =
            dataStore.data.map { preferences ->
                sanitizeNavBarCornerRadius(
                    preferences[PreferencesKeys.NAV_BAR_CORNER_RADIUS] ?: DEFAULT_NAV_BAR_CORNER_RADIUS
                )
            }.distinctUntilChanged()

    suspend fun setNavBarCornerRadius(radius: Int) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.NAV_BAR_CORNER_RADIUS] = sanitizeNavBarCornerRadius(radius)
        }
    }

    val navBarStyleFlow: Flow<String> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.NAV_BAR_STYLE] ?: NavBarStyle.DEFAULT
            }.distinctUntilChanged()

    suspend fun setNavBarStyle(style: String) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.NAV_BAR_STYLE] = style }
    }

    val navBarCompactModeFlow: Flow<Boolean> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.NAV_BAR_COMPACT_MODE] ?: false
            }.distinctUntilChanged()

    suspend fun setNavBarCompactMode(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.NAV_BAR_COMPACT_MODE] = enabled
        }
    }

    /** Most recent first; at most [SETTINGS_SEARCH_HISTORY_LIMIT] queries. */
    val settingsSearchHistoryFlow: Flow<List<String>> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.SETTINGS_SEARCH_HISTORY].toSearchHistory()
        }.distinctUntilChanged()

    /** Moves [query] to the front, dropping an earlier copy of it (case-insensitively) and the overflow. */
    suspend fun addSettingsSearchHistory(query: String) {
        val entry = query.trim().replace(SEARCH_HISTORY_SEPARATOR, ' ')
        if (entry.isEmpty()) return
        dataStore.edit { preferences ->
            val kept = preferences[PreferencesKeys.SETTINGS_SEARCH_HISTORY].toSearchHistory()
                .filterNot { it.equals(entry, ignoreCase = true) }
            preferences[PreferencesKeys.SETTINGS_SEARCH_HISTORY] = (listOf(entry) + kept)
                .take(SETTINGS_SEARCH_HISTORY_LIMIT)
                .joinToString(SEARCH_HISTORY_SEPARATOR.toString())
        }
    }

    suspend fun removeSettingsSearchHistory(query: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SETTINGS_SEARCH_HISTORY] =
                preferences[PreferencesKeys.SETTINGS_SEARCH_HISTORY].toSearchHistory()
                    .filterNot { it.equals(query, ignoreCase = true) }
                    .joinToString(SEARCH_HISTORY_SEPARATOR.toString())
        }
    }

    suspend fun clearSettingsSearchHistory() {
        dataStore.edit { preferences -> preferences.remove(PreferencesKeys.SETTINGS_SEARCH_HISTORY) }
    }

    private fun String?.toSearchHistory(): List<String> =
        this?.split(SEARCH_HISTORY_SEPARATOR)?.filter { it.isNotBlank() }.orEmpty()

    val libraryNavigationModeFlow: Flow<String> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.LIBRARY_NAVIGATION_MODE]
                        ?: LibraryNavigationMode.TAB_ROW
            }.distinctUntilChanged()

    suspend fun setLibraryNavigationMode(mode: String) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.LIBRARY_NAVIGATION_MODE] = mode
        }
    }

    val carouselStyleFlow: Flow<String> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.CAROUSEL_STYLE] ?: CarouselStyle.NO_PEEK
            }.distinctUntilChanged()

    suspend fun setCarouselStyle(style: String) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.CAROUSEL_STYLE] = style }
    }

    val seekbarStyleFlow: Flow<SeekbarStyle> =
            dataStore.data.map { preferences ->
                SeekbarStyle.fromStorage(preferences[PreferencesKeys.SEEKBAR_STYLE])
            }.distinctUntilChanged()

    suspend fun setSeekbarStyle(style: SeekbarStyle) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.SEEKBAR_STYLE] = style.storageValue }
    }

    val launchTabFlow: Flow<String> =
            dataStore.data.map { preferences ->
                preferences[PreferencesKeys.LAUNCH_TAB] ?: LaunchTab.HOME
            }.distinctUntilChanged()

    suspend fun setLaunchTab(tab: String) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.LAUNCH_TAB] = tab }
    }

    suspend fun setKeepPlayingInBackground(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.KEEP_PLAYING_IN_BACKGROUND] = enabled
        }
    }

    suspend fun setKeepScreenAwakeWhilePlaying(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.KEEP_SCREEN_AWAKE_WHILE_PLAYING] = enabled
        }
    }

    suspend fun setResumeOnHeadsetReconnect(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.RESUME_ON_HEADSET_RECONNECT] = enabled
        }
    }

    suspend fun setBluetoothAutoPlay(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.BLUETOOTH_AUTOPLAY] = enabled
        }
    }

    suspend fun setBluetoothAutoPlaySource(source: AutoPlaySource) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.BLUETOOTH_AUTOPLAY_SOURCE] = source.storageKey
        }
    }

    suspend fun setQsTilePlaySource(source: AutoPlaySource) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.QS_TILE_PLAY_SOURCE] = source.storageKey
        }
    }

    suspend fun setDelayAllFullPlayerContent(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_ALL] = enabled

            preferences[PreferencesKeys.FULL_PLAYER_DELAY_ALBUM] = enabled
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_METADATA] = enabled
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_PROGRESS] = enabled
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_CONTROLS] = enabled
        }
    }

    suspend fun setDelayAlbumCarousel(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_ALBUM] = enabled
        }
    }

    suspend fun setDelaySongMetadata(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_METADATA] = enabled
        }
    }

    suspend fun setDelayProgressBar(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_PROGRESS] = enabled
        }
    }

    suspend fun setDelayControls(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_CONTROLS] = enabled
        }
    }

    suspend fun setFullPlayerPlaceholders(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDERS] = enabled
            if (!enabled) {
                preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDER_TRANSPARENT] = false
            }
        }
    }

    suspend fun setTransparentPlaceholders(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDER_TRANSPARENT] = enabled
        }
    }

    suspend fun setFullPlayerPlaceholdersOnClose(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_PLACEHOLDERS_ON_CLOSE] = enabled
        }
    }

    suspend fun setFullPlayerSwitchOnDragRelease(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_SWITCH_ON_DRAG_RELEASE] = enabled
        }
    }

    suspend fun setFullPlayerAppearThreshold(thresholdPercent: Int) {
        val coercedValue = thresholdPercent.coerceIn(0, 100)
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_DELAY_THRESHOLD] = coercedValue
        }
    }

    suspend fun setFullPlayerCloseThreshold(thresholdPercent: Int) {
        val coercedValue = thresholdPercent.coerceIn(0, 100)
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FULL_PLAYER_CLOSE_THRESHOLD] = coercedValue
        }
    }

    suspend fun clearDeprecatedPlayerSheetPreference() {
        dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.USE_PLAYER_SHEET_V2)
        }
    }

    val useAnimatedLyricsFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.USE_ANIMATED_LYRICS] ?: false
        }.distinctUntilChanged()

    suspend fun setUseAnimatedLyrics(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_ANIMATED_LYRICS] = enabled
        }
    }

    val animatedLyricsBlurEnabledFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.ANIMATED_LYRICS_BLUR_ENABLED] ?: true
        }.distinctUntilChanged()

    suspend fun setAnimatedLyricsBlurEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ANIMATED_LYRICS_BLUR_ENABLED] = enabled
        }
    }

    val animatedLyricsBlurStrengthFlow: Flow<Float> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.ANIMATED_LYRICS_BLUR_STRENGTH] ?: DEFAULT_LYRICS_BLUR_STRENGTH
        }.distinctUntilChanged()

    suspend fun setAnimatedLyricsBlurStrength(strength: Float) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ANIMATED_LYRICS_BLUR_STRENGTH] = strength
        }
    }

    val lyricsFontSizeFlow: Flow<Float> = dataStore.data
        .map { preferences ->
            sanitizeLyricsFontSize(preferences[LYRICS_FONT_SIZE_SP_KEY] ?: DEFAULT_LYRICS_FONT_SIZE_SP)
        }
        .distinctUntilChanged()

    suspend fun setLyricsFontSize(fontSizeSp: Float) {
        dataStore.edit { preferences ->
            preferences[LYRICS_FONT_SIZE_SP_KEY] = sanitizeLyricsFontSize(fontSizeSp)
        }
    }

    val lyricsWordHighlightStyleFlow: Flow<LyricsWordHighlightStyle> = dataStore.data
        .map { preferences ->
            LyricsWordHighlightStyle.fromStorage(preferences[LYRICS_WORD_HIGHLIGHT_STYLE_KEY])
        }
        .distinctUntilChanged()

    suspend fun setLyricsWordHighlightStyle(style: LyricsWordHighlightStyle) {
        dataStore.edit { preferences ->
            preferences[LYRICS_WORD_HIGHLIGHT_STYLE_KEY] = style.storageValue
        }
    }

    val lyricsDuetLayoutEnabledFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[LYRICS_DUET_LAYOUT_KEY] ?: DEFAULT_LYRICS_DUET_LAYOUT_ENABLED
        }
        .distinctUntilChanged()

    suspend fun setLyricsDuetLayoutEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[LYRICS_DUET_LAYOUT_KEY] = enabled
        }
    }

    val showLyricsBackgroundVocalsFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[SHOW_LYRICS_BACKGROUND_VOCALS_KEY] ?: DEFAULT_SHOW_LYRICS_BACKGROUND_VOCALS
        }
        .distinctUntilChanged()

    suspend fun setShowLyricsBackgroundVocals(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[SHOW_LYRICS_BACKGROUND_VOCALS_KEY] = enabled
        }
    }

    val showLyricsOnPlayerFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[SHOW_LYRICS_ON_PLAYER_KEY] ?: DEFAULT_SHOW_LYRICS_ON_PLAYER
        }
        .distinctUntilChanged()

    suspend fun setShowLyricsOnPlayer(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[SHOW_LYRICS_ON_PLAYER_KEY] = enabled
        }
    }

    val lyricsAlwaysKeepScreenOnFlow: Flow<Boolean> = dataStore.data
        .map { preferences -> preferences[LYRICS_ALWAYS_KEEP_SCREEN_ON_KEY] ?: false }
        .distinctUntilChanged()

    suspend fun setLyricsAlwaysKeepScreenOn(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[LYRICS_ALWAYS_KEEP_SCREEN_ON_KEY] = enabled
        }
    }

    val libraryTabsOrderFlow: Flow<String?> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.LIBRARY_TABS_ORDER]
        }.distinctUntilChanged()

    suspend fun saveLibraryTabsOrder(order: String) {
        dataStore.edit { preferences -> preferences[PreferencesKeys.LIBRARY_TABS_ORDER] = order }
    }

    suspend fun resetLibraryTabsOrder() {
        dataStore.edit { preferences -> preferences.remove(PreferencesKeys.LIBRARY_TABS_ORDER) }
    }

    /**
     * One-shot backfill of the Folders tab for orders saved before it existed.
     *
     * The stored order doubles as the list of *visible* tabs, so this must never run more
     * than once: re-adding FOLDERS on every launch would undo a user who deliberately hid
     * that tab.
     */
    suspend fun migrateTabOrder() {
        if (dataStore.data.first()[PreferencesKeys.LIBRARY_TABS_FOLDERS_MIGRATED] == true) return
        dataStore.edit { preferences ->
            if (preferences[PreferencesKeys.LIBRARY_TABS_FOLDERS_MIGRATED] == true) return@edit
            preferences[PreferencesKeys.LIBRARY_TABS_FOLDERS_MIGRATED] = true

            val orderJson = preferences[PreferencesKeys.LIBRARY_TABS_ORDER] ?: return@edit
            val order = runCatching {
                json.decodeFromString<MutableList<String>>(orderJson)
            }.getOrNull() ?: return@edit // Abort on malformed data; don't overwrite user data.

            if ("FOLDERS" !in order) {
                val insertAfter = order.indexOf("LIKED").takeIf { it != -1 } ?: order.lastIndex
                order.add(insertAfter + 1, "FOLDERS")
                preferences[PreferencesKeys.LIBRARY_TABS_ORDER] = json.encodeToString(order)
            }
        }
    }

    /**
     * One-shot backfill of the Genres tab, appended last, for orders saved before it existed.
     *
     * Like [migrateTabOrder] it runs once, so a user who later hides Genres keeps it hidden.
     * Appending keeps every existing tab at its index, which the remembered last tab relies on.
     */
    suspend fun migrateGenresTab() {
        if (dataStore.data.first()[PreferencesKeys.LIBRARY_TABS_GENRES_MIGRATED] == true) return
        dataStore.edit { preferences ->
            if (preferences[PreferencesKeys.LIBRARY_TABS_GENRES_MIGRATED] == true) return@edit
            preferences[PreferencesKeys.LIBRARY_TABS_GENRES_MIGRATED] = true

            val orderJson = preferences[PreferencesKeys.LIBRARY_TABS_ORDER] ?: return@edit
            val order = runCatching {
                json.decodeFromString<MutableList<String>>(orderJson)
            }.getOrNull() ?: return@edit // Abort on malformed data; don't overwrite user data.

            if (order.isNotEmpty() && "GENRES" !in order) {
                order.add("GENRES")
                preferences[PreferencesKeys.LIBRARY_TABS_ORDER] = json.encodeToString(order)
            }
        }
    }

    val isFoldersPlaylistViewFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.IS_FOLDERS_PLAYLIST_VIEW] ?: false
        }.distinctUntilChanged()

    val hideLocalMediaFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.HIDE_LOCAL_MEDIA] ?: false
        }.distinctUntilChanged()

    val foldersSourceFlow: Flow<FolderSource> = dataStore.data
        .map { preferences ->
            FolderSource.fromStorageKey(preferences[PreferencesKeys.FOLDERS_SOURCE])
        }.distinctUntilChanged()

    val navidromeSelectedMusicFolderIdsFlow: Flow<Set<String>> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.NAVIDROME_SELECTED_MUSIC_FOLDER_IDS].orEmpty()
        }
        .distinctUntilChanged()

    val jellyfinSelectedLibraryIdsFlow: Flow<Set<String>> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.JELLYFIN_SELECTED_LIBRARY_IDS].orEmpty()
        }
        .distinctUntilChanged()

    val jellyfinSyncFavoritesFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.JELLYFIN_SYNC_FAVORITES] ?: false
        }
        .distinctUntilChanged()

    /** Save the queue of Navidrome/Subsonic songs to the server. Off by default. */
    val navidromeSyncPlayQueueFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.NAVIDROME_SYNC_PLAY_QUEUE] ?: false
        }
        .distinctUntilChanged()

    suspend fun setNavidromeSyncPlayQueue(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.NAVIDROME_SYNC_PLAY_QUEUE] = enabled
        }
    }

    val folderBackGestureNavigationFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.FOLDER_BACK_GESTURE_NAVIGATION] ?: true
        }.distinctUntilChanged()

    val useSmoothCornersFlow: Flow<Boolean> = dataStore.data
        .map { preferences ->
            preferences[PreferencesKeys.USE_SMOOTH_CORNERS] ?: false
        }.distinctUntilChanged()

    suspend fun setUseSmoothCorners(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_SMOOTH_CORNERS] = enabled
        }
    }

    suspend fun setFoldersPlaylistView(isPlaylistView: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.IS_FOLDERS_PLAYLIST_VIEW] = isPlaylistView
        }
    }

    suspend fun setHideLocalMedia(hide: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.HIDE_LOCAL_MEDIA] = hide
        }
    }

    suspend fun setFoldersSource(source: FolderSource) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FOLDERS_SOURCE] = source.storageKey
        }
    }

    suspend fun setNavidromeSelectedMusicFolderIds(folderIds: Set<String>) {
        dataStore.edit { preferences ->
            if (folderIds.isEmpty()) {
                preferences.remove(PreferencesKeys.NAVIDROME_SELECTED_MUSIC_FOLDER_IDS)
            } else {
                preferences[PreferencesKeys.NAVIDROME_SELECTED_MUSIC_FOLDER_IDS] = folderIds
            }
        }
    }

    suspend fun clearNavidromeSelectedMusicFolderIds() {
        dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.NAVIDROME_SELECTED_MUSIC_FOLDER_IDS)
        }
    }

    suspend fun setJellyfinSelectedLibraryIds(libraryIds: Set<String>) {
        dataStore.edit { preferences ->
            if (libraryIds.isEmpty()) {
                preferences.remove(PreferencesKeys.JELLYFIN_SELECTED_LIBRARY_IDS)
            } else {
                preferences[PreferencesKeys.JELLYFIN_SELECTED_LIBRARY_IDS] = libraryIds
            }
        }
    }

    suspend fun clearJellyfinSelectedLibraryIds() {
        dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.JELLYFIN_SELECTED_LIBRARY_IDS)
        }
    }

    suspend fun setJellyfinSyncFavorites(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.JELLYFIN_SYNC_FAVORITES] = enabled
        }
    }

    suspend fun clearJellyfinSyncFavorites() {
        dataStore.edit { preferences ->
            preferences.remove(PreferencesKeys.JELLYFIN_SYNC_FAVORITES)
        }
    }

    suspend fun setFolderBackGestureNavigation(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FOLDER_BACK_GESTURE_NAVIGATION] = enabled
        }
    }

    /**
     * Album art quality for player view.
     * Controls the maximum resolution for album artwork displayed in the full player.
     * Thumbnails in lists always use low resolution (256px) for optimal performance.
     */
    val albumArtQualityFlow: Flow<AlbumArtQuality> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.ALBUM_ART_QUALITY]
                ?.let {
                    try { AlbumArtQuality.valueOf(it) }
                    catch (e: Exception) { AlbumArtQuality.HIGH }
                }
                ?: AlbumArtQuality.HIGH
        }.distinctUntilChanged()

    suspend fun setAlbumArtQuality(quality: AlbumArtQuality) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ALBUM_ART_QUALITY] = quality.name
        }
    }

    val albumArtCacheLimitMbFlow: Flow<Int> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.ALBUM_ART_CACHE_LIMIT_MB] ?: DEFAULT_ALBUM_ART_CACHE_LIMIT_MB
        }.distinctUntilChanged()

    suspend fun setAlbumArtCacheLimitMb(limitMb: Int) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.ALBUM_ART_CACHE_LIMIT_MB] = limitMb.coerceIn(50, 1500)
        }
    }

    /**
     * Whether a cover image sitting next to the audio file (cover.jpg, folder.jpg, …) should be
     * used as album art in preference to embedded artwork. Off by default: folder images are only
     * trusted when the user explicitly opts in, because generic directories can hold unrelated
     * pictures. See [com.pixel.player.utils.AlbumArtUtils.findExternalAlbumArtFile].
     */
    val useFolderAlbumArtFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            val enabled = preferences[PreferencesKeys.USE_FOLDER_ALBUM_ART] ?: false
            fastFlagsPrefs?.let { prefs ->
                if (!prefs.contains(FAST_FLAG_USE_FOLDER_ALBUM_ART) ||
                    prefs.getBoolean(FAST_FLAG_USE_FOLDER_ALBUM_ART, false) != enabled
                ) {
                    prefs.edit().putBoolean(FAST_FLAG_USE_FOLDER_ALBUM_ART, enabled).apply()
                }
            }
            enabled
        }.distinctUntilChanged()

    suspend fun setUseFolderAlbumArt(enabled: Boolean) {
        fastFlagsPrefs?.edit()?.putBoolean(FAST_FLAG_USE_FOLDER_ALBUM_ART, enabled)?.apply()
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.USE_FOLDER_ALBUM_ART] = enabled
        }
    }

    /**
     * The effective folder-cover state the artwork cache was last built under, or null if it has
     * never been recorded.
     *
     * Persisted because the cache it describes is: covers live in `filesDir` and outlive the
     * process, so an in-memory flag could not tell whether entries were produced with or without
     * folder access. Effective means the preference *and* the image permission — losing the
     * permission silently changes what gets cached just as much as switching the setting off.
     */
    val folderAlbumArtCacheStateFlow: Flow<Boolean?> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.FOLDER_ALBUM_ART_CACHE_STATE]
        }.distinctUntilChanged()

    suspend fun setFolderAlbumArtCacheState(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.FOLDER_ALBUM_ART_CACHE_STATE] = enabled
        }
    }

    /**
     * Whether tapping the background area of the player sheet closes it.
     * Default is false to avoid accidental dismissals while interacting with the full player.
     */
    val tapBackgroundClosesPlayerFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.TAP_BACKGROUND_CLOSES_PLAYER] ?: false
        }.distinctUntilChanged()

    suspend fun setTapBackgroundClosesPlayer(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.TAP_BACKGROUND_CLOSES_PLAYER] = enabled
        }
    }

    /**
     * Whether horizontal swipes on the mini player change track, moving dismissal to a downward
     * swipe. Off by default, where short swipes change track and long swipes dismiss.
     */
    val miniPlayerSwipeToSkipFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.MINI_PLAYER_SWIPE_TO_SKIP] ?: false
        }.distinctUntilChanged()

    suspend fun setMiniPlayerSwipeToSkip(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.MINI_PLAYER_SWIPE_TO_SKIP] = enabled
        }
    }

    val nowPlayingControlsFlow: Flow<NowPlayingControlsPreferences> =
        dataStore.data.map { preferences ->
            NowPlayingControlsPreferences(
                miniPlayerProgressStyle = MiniPlayerProgressStyle.fromStorageKey(
                    preferences[PreferencesKeys.MINI_PLAYER_PROGRESS_STYLE]
                ),
                playPauseShapeStyle = PlayPauseShapeStyle.fromStorageKey(
                    preferences[PreferencesKeys.PLAY_PAUSE_SHAPE_STYLE]
                ),
                playPauseMatchesSkip = preferences[PreferencesKeys.PLAY_PAUSE_MATCHES_SKIP] ?: false,
                coverDoubleTapSeek = preferences[PreferencesKeys.COVER_DOUBLE_TAP_SEEK] ?: true,
                showRemainingTime = preferences[PreferencesKeys.SHOW_REMAINING_TIME] ?: false,
                toolbarButtons = PlayerToolbarButton.fromStorageKeys(
                    preferences[PreferencesKeys.PLAYER_TOOLBAR_BUTTONS].orEmpty().split(',')
                )
            )
        }.distinctUntilChanged()

    suspend fun setPlayerToolbarButtons(buttons: List<PlayerToolbarButton>) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.PLAYER_TOOLBAR_BUTTONS] = buttons.joinToString(",") { it.storageKey }
        }
    }

    suspend fun resetPlayerToolbarButtons() {
        dataStore.edit { preferences -> preferences.remove(PreferencesKeys.PLAYER_TOOLBAR_BUTTONS) }
    }

    suspend fun setMiniPlayerProgressStyle(style: MiniPlayerProgressStyle) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.MINI_PLAYER_PROGRESS_STYLE] = style.storageKey
        }
    }

    suspend fun setPlayPauseShapeStyle(style: PlayPauseShapeStyle) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.PLAY_PAUSE_SHAPE_STYLE] = style.storageKey
        }
    }

    suspend fun setPlayPauseMatchesSkip(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.PLAY_PAUSE_MATCHES_SKIP] = enabled
        }
    }

    suspend fun setShowRemainingTime(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SHOW_REMAINING_TIME] = enabled
        }
    }

    suspend fun setCoverDoubleTapSeek(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.COVER_DOUBLE_TAP_SEEK] = enabled
        }
    }

    /**
     * Whether skipping to another song from the app's own controls while paused starts
     * playback. On by default.
     */
    val autoplayOnSkipFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.AUTOPLAY_ON_SKIP] ?: true
        }.distinctUntilChanged()

    suspend fun setAutoplayOnSkip(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.AUTOPLAY_ON_SKIP] = enabled
        }
    }

    /**
     * Whether the queue loops: Next on the last song and the end of the last song go back to
     * the first one, as with repeat all. Off by default.
     */
    val circularQueuePlaybackFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.CIRCULAR_QUEUE_PLAYBACK] ?: false
        }.distinctUntilChanged()

    suspend fun setCircularQueuePlayback(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.CIRCULAR_QUEUE_PLAYBACK] = enabled
        }
    }

    /**
     * Keep playing: when the queue is about to end, similar songs are added to it. Off by default.
     */
    val keepPlayingSimilarSongsFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.KEEP_PLAYING_SIMILAR_SONGS] ?: false
        }.distinctUntilChanged()

    suspend fun setKeepPlayingSimilarSongs(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.KEEP_PLAYING_SIMILAR_SONGS] = enabled
        }
    }

    /**
     * What previous does partway through a song. Applies to the app's own controls and to the
     * session (notification, lock screen, headset keys, Android Auto, widget). Restarts by default.
     */
    val previousButtonBehaviorFlow: Flow<PreviousButtonBehavior> =
        dataStore.data.map { preferences ->
            PreviousButtonBehavior.fromStorageKey(preferences[PreferencesKeys.PREVIOUS_BUTTON_BEHAVIOR])
        }.distinctUntilChanged()

    suspend fun setPreviousButtonBehavior(behavior: PreviousButtonBehavior) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.PREVIOUS_BUTTON_BEHAVIOR] = behavior.storageKey
        }
    }

    /** Whether next and previous move between the chapters of a song that has some. On by default. */
    val chapterSkipEnabledFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.CHAPTER_SKIP_ENABLED] ?: true
        }.distinctUntilChanged()

    suspend fun setChapterSkipEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.CHAPTER_SKIP_ENABLED] = enabled
        }
    }

    val swipeToQueueActionFlow: Flow<SwipeToQueueAction> =
        dataStore.data.map { preferences ->
            SwipeToQueueAction.fromStorageKey(preferences[PreferencesKeys.SWIPE_TO_QUEUE_ACTION])
        }.distinctUntilChanged()

    suspend fun setSwipeToQueueAction(action: SwipeToQueueAction) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SWIPE_TO_QUEUE_ACTION] = action.storageKey
        }
    }

    val songTapActionFlow: Flow<SongTapAction> =
        dataStore.data.map { preferences ->
            SongTapAction.fromStorageKey(preferences[PreferencesKeys.SONG_TAP_ACTION])
        }.distinctUntilChanged()

    suspend fun setSongTapAction(action: SongTapAction) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SONG_TAP_ACTION] = action.storageKey
        }
    }

    val songMenuFlow: Flow<SongMenu> =
        dataStore.data.map { preferences -> preferences[PreferencesKeys.SONG_MENU] }
            .distinctUntilChanged()
            .map(SongMenu::decode)

    suspend fun setSongMenu(menu: SongMenu) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.SONG_MENU] = menu.encode()
        }
    }

    suspend fun resetSongMenu() {
        dataStore.edit { preferences -> preferences.remove(PreferencesKeys.SONG_MENU) }
    }

    val hapticsEnabledFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.HAPTICS_ENABLED] ?: true
        }.distinctUntilChanged()

    suspend fun setHapticsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.HAPTICS_ENABLED] = enabled
        }
    }

    val advancedPerformanceDiagnosticsSettingsFlow: Flow<AdvancedPerformanceDiagnosticsSettings> =
        dataStore.data.map { preferences ->
            AdvancedPerformanceDiagnosticsSettings(
                enabled = preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED] ?: false,
                sessionStartedEpochMs =
                    preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_STARTED_AT],
                expiresAtEpochMs =
                    preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT]
            )
        }.distinctUntilChanged()

    suspend fun setAdvancedPerformanceDiagnosticsEnabled(enabled: Boolean) {
        dataStore.edit { preferences ->
            if (enabled) {
                val now = System.currentTimeMillis()
                preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED] = true
                preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_STARTED_AT] = now
                preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT] =
                    now + AdvancedPerformanceDiagnostics.DEFAULT_SESSION_DURATION_MS
            } else {
                preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED] = false
                preferences.remove(PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_STARTED_AT)
                preferences.remove(PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT)
            }
        }
    }

    suspend fun disableExpiredAdvancedPerformanceDiagnostics(nowEpochMs: Long = System.currentTimeMillis()) {
        dataStore.edit { preferences ->
            val enabled = preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED] ?: false
            val expiresAt = preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT]
            if (enabled && (expiresAt == null || nowEpochMs >= expiresAt)) {
                preferences[PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_ENABLED] = false
                preferences.remove(PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_STARTED_AT)
                preferences.remove(PreferencesKeys.ADVANCED_PERFORMANCE_DIAGNOSTICS_EXPIRES_AT)
            }
        }
    }

    suspend fun clearPreferencesByKeys(keyNames: Set<String>) {
        if (keyNames.isEmpty()) return
        dataStore.orThrow.edit { preferences ->
            preferences.asMap().keys
                .filter { key -> key.name in keyNames && key.name !in backupExcludedKeyNames }
                .forEach { key ->
                    @Suppress("UNCHECKED_CAST")
                    preferences.remove(key as Preferences.Key<Any>)
                }
        }
    }

    suspend fun exportPreferencesForBackup(): List<PreferenceBackupEntry> {
        val snapshot = dataStore.data.first().asMap()
        return snapshot.mapNotNull { (key, value) ->
            val keyName = key.name
            if (keyName in backupExcludedKeyNames) {
                return@mapNotNull null
            }
            when (value) {
                is String -> PreferenceBackupEntry(
                    key = keyName,
                    type = "string",
                    stringValue = value
                )
                is Int -> PreferenceBackupEntry(
                    key = keyName,
                    type = "int",
                    intValue = value
                )
                is Long -> PreferenceBackupEntry(
                    key = keyName,
                    type = "long",
                    longValue = value
                )
                is Boolean -> PreferenceBackupEntry(
                    key = keyName,
                    type = "boolean",
                    booleanValue = value
                )
                is Float -> PreferenceBackupEntry(
                    key = keyName,
                    type = "float",
                    floatValue = value
                )
                is Double -> PreferenceBackupEntry(
                    key = keyName,
                    type = "double",
                    doubleValue = value
                )
                is Set<*> -> {
                    val stringSet = value.filterIsInstance<String>().toSet()
                    PreferenceBackupEntry(
                        key = keyName,
                        type = "string_set",
                        stringSetValue = stringSet
                    )
                }
                else -> null
            }
        }
    }

    private val _importedFromBackup =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits after a backup wrote preferences, for whoever read some of them only once. */
    val importedFromBackup: Flow<Unit> = _importedFromBackup

    /**
     * Writes [entries], and with [clearExisting] removes every other preference but [keptKeyNames].
     * Both happen in one step, so nobody sees the defaults in between.
     */
    suspend fun importPreferencesFromBackup(
        entries: List<PreferenceBackupEntry>,
        clearExisting: Boolean = true,
        keptKeyNames: Set<String> = emptySet()
    ) {
        dataStore.orThrow.edit { preferences ->
            if (clearExisting) {
                preferences.asMap().keys
                    .filterNot { key -> key.name in backupExcludedKeyNames || key.name in keptKeyNames }
                    .forEach { key ->
                        @Suppress("UNCHECKED_CAST")
                        preferences.remove(key as Preferences.Key<Any>)
                    }
            }

            entries.forEach { entry ->
                if (entry.key in backupExcludedKeyNames) {
                    return@forEach
                }
                when (entry.type) {
                    "string" -> {
                        val value = entry.stringValue ?: return@forEach
                        preferences[stringPreferencesKey(entry.key)] = value
                    }
                    "int" -> {
                        val value = entry.intValue
                            ?: entry.doubleValue?.toInt()
                            ?: entry.longValue?.toInt()
                            ?: return@forEach
                        preferences[intPreferencesKey(entry.key)] = value
                    }
                    "long" -> {
                        val value = entry.longValue
                            ?: entry.doubleValue?.toLong()
                            ?: entry.intValue?.toLong()
                            ?: return@forEach
                        preferences[longPreferencesKey(entry.key)] = value
                    }
                    "boolean" -> {
                        val value = entry.booleanValue ?: return@forEach
                        preferences[booleanPreferencesKey(entry.key)] = value
                    }
                    "float" -> {
                        val value = entry.floatValue
                            ?: entry.doubleValue?.toFloat()
                            ?: return@forEach
                        preferences[androidx.datastore.preferences.core.floatPreferencesKey(entry.key)] = value
                    }
                    "double" -> {
                        val value = entry.doubleValue
                            ?: entry.floatValue?.toDouble()
                            ?: return@forEach
                        preferences[androidx.datastore.preferences.core.doublePreferencesKey(entry.key)] = value
                    }
                    "string_set" -> {
                        val value = entry.stringSetValue ?: return@forEach
                        preferences[stringSetPreferencesKey(entry.key)] = value
                    }
                }
            }
        }
        _importedFromBackup.tryEmit(Unit)
    }

    val collagePatternFlow: Flow<CollagePattern> =
        dataStore.data.map { preferences ->
            CollagePattern.fromStorageKey(preferences[PreferencesKeys.COLLAGE_PATTERN])
        }.distinctUntilChanged()

    suspend fun setCollagePattern(pattern: CollagePattern) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.COLLAGE_PATTERN] = pattern.storageKey
        }
    }

    val collageAutoRotateFlow: Flow<Boolean> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.COLLAGE_AUTO_ROTATE] ?: false
        }.distinctUntilChanged()

    suspend fun setCollageAutoRotate(enabled: Boolean) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.COLLAGE_AUTO_ROTATE] = enabled
        }
    }

    /** The pattern auto-rotate showed last, or null before its first turn. */
    val collageLastRotationPatternFlow: Flow<CollagePattern?> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.COLLAGE_LAST_ROTATION_PATTERN]?.let(CollagePattern::fromStorageKey)
        }.distinctUntilChanged()

    suspend fun setCollageLastRotationPattern(pattern: CollagePattern) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.COLLAGE_LAST_ROTATION_PATTERN] = pattern.storageKey
        }
    }

    val collageMotionFlow: Flow<CollageMotion> =
        dataStore.data.map { preferences ->
            CollageMotion.fromStorageKey(preferences[PreferencesKeys.COLLAGE_MOTION])
        }.distinctUntilChanged()

    suspend fun setCollageMotion(motion: CollageMotion) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.COLLAGE_MOTION] = motion.storageKey
        }
    }

    val collageSpacingFlow: Flow<CollageSpacing> =
        dataStore.data.map { preferences ->
            CollageSpacing.fromStorageKey(preferences[PreferencesKeys.COLLAGE_SPACING])
        }.distinctUntilChanged()

    suspend fun setCollageSpacing(spacing: CollageSpacing) {
        dataStore.edit { preferences ->
            preferences[PreferencesKeys.COLLAGE_SPACING] = spacing.storageKey
        }
    }

    val lastPlaylistIdFlow: Flow<String?> =
        dataStore.data.map { preferences ->
            preferences[PreferencesKeys.LAST_PLAYLIST_ID]?.takeIf { it.isNotBlank() }
        }.distinctUntilChanged()

    val lastPlaylistNameFlow: Flow<String?> =
        dataStore.data.map { it[PreferencesKeys.LAST_PLAYLIST_NAME] }.distinctUntilChanged()

    suspend fun setLastPlaylist(playlistId: String, playlistName: String) {
        dataStore.edit {
            it[PreferencesKeys.LAST_PLAYLIST_ID] = playlistId
            it[PreferencesKeys.LAST_PLAYLIST_NAME] = playlistName
        }
    }

    suspend fun clearLastPlaylist() {
        dataStore.edit {
            it.remove(PreferencesKeys.LAST_PLAYLIST_ID)
            it.remove(PreferencesKeys.LAST_PLAYLIST_NAME)
        }
    }
}
