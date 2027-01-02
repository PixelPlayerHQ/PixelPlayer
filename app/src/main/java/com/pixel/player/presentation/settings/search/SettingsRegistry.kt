package com.pixel.player.presentation.settings.search

import com.pixel.player.R
import com.pixel.player.presentation.equalizer.advanced.AdvancedAudioSettingKeys
import com.pixel.player.presentation.model.SettingsCategory
import com.pixel.player.presentation.navidrome.streaming.NavidromeStreamingSettingKeys
import com.pixel.player.presentation.youtube.YouTubeMusicSettingKeys
import com.pixel.player.presentation.navigation.Screen
import com.pixel.player.presentation.navigation.navigateSafely
import com.pixel.player.presentation.viewmodel.SettingsUiState

object SettingsRegistry {

    /** The setting that a result for [spec] opens: itself, or the one to switch on while its row is hidden. */
    fun shownSetting(spec: SettingSpec, uiState: SettingsUiState): SettingSpec {
        val parent = spec.parentId?.takeUnless { spec.isAvailable(uiState) } ?: return spec
        return shownSetting(allSettings.first { it.id == parent }, uiState)
    }

    val allSettings: List<SettingSpec> by lazy {
        listOf(
            // --- LIBRARY CATEGORY ---
            SettingSpec(
                id = "library_excluded_directories",
                itemKey = "item_library_excluded_directories",
                titleRes = R.string.setcat_excluded_directories_title,
                subtitleRes = R.string.setcat_excluded_directories_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.ExcludedDirectories.route,
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("folder", "ignore", "exclude", "blacklist", "directories", "hidden")
            ),
            SettingSpec(
                id = "library_hidden_songs",
                itemKey = "item_library_hidden_songs",
                titleRes = R.string.hidden_songs_title,
                subtitleRes = R.string.hidden_songs_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.HiddenSongs.route,
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("hide", "unhide", "exclude", "ignore", "recordings", "blacklist")
            ),
            SettingSpec(
                id = "library_artists",
                itemKey = "item_library_artists",
                titleRes = R.string.setcat_artists_title,
                subtitleRes = R.string.setcat_artists_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.ArtistSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("artist", "delimiters", "split", "multi artist", "parsing", "separator")
            ),
            SettingSpec(
                id = "library_group_local_albums_by_title",
                itemKey = "item_library_group_local_albums_by_title",
                titleRes = R.string.setcat_group_local_albums_by_title,
                subtitleRes = R.string.setcat_group_local_albums_by_title_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("album artist", "album title", "merge albums", "split albums", "compilation"),
                getValue = { it.groupLocalAlbumsByTitle },
                onToggle = { viewModel, checked -> viewModel.setGroupLocalAlbumsByTitle(checked) }
            ),
            // Rows of the artist settings page. createRoute(), not .route: the raw route
            // already ends in "?highlightKey={highlightKey}".
            SettingSpec(
                id = "artist_char_delimiters",
                itemKey = "item_artist_char_delimiters",
                titleRes = R.string.presentation_batch_g_artist_item_char_delimiters,
                subtitleRes = R.string.setcat_artists_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.ArtistSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "delimiter", "separator", "split artists", "multiple artists", "slash", "semicolon", "comma"
                )
            ),
            SettingSpec(
                id = "artist_word_delimiters",
                itemKey = "item_artist_word_delimiters",
                titleRes = R.string.presentation_batch_g_artist_item_word_delimiters,
                subtitleRes = R.string.setcat_artists_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.ArtistSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("word delimiter", "feat", "featuring", "ft", "split artists")
            ),
            // Navigable rather than SWITCH: these toggles live in ArtistSettingsViewModel,
            // not in SettingsUiState.
            SettingSpec(
                id = "artist_extract_from_title",
                itemKey = "item_artist_extract_from_title",
                titleRes = R.string.presentation_batch_g_artist_extract_from_title,
                subtitleRes = R.string.presentation_batch_g_artist_extract_from_title_sub,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.ArtistSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("feat in title", "featured artists", "extract artists", "song title")
            ),
            SettingSpec(
                id = "artist_group_by_album_artist",
                itemKey = "item_artist_group_by_album_artist",
                titleRes = R.string.presentation_batch_g_artist_group_by_album_artist,
                subtitleRes = R.string.presentation_batch_g_artist_group_by_album_artist_sub,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.ArtistSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("album artist", "group albums", "collaborations", "compilation", "organize")
            ),
            SettingSpec(
                id = "artist_albums_collapsed_by_default",
                itemKey = "item_artist_albums_collapsed_by_default",
                titleRes = R.string.artist_page_albums_collapsed_by_default,
                subtitleRes = R.string.artist_page_albums_collapsed_by_default_sub,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.ArtistSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("collapse", "collapsed", "expand", "fold", "artist page", "album list")
            ),
            // An action because the stats route declares no highlightKey argument to append.
            SettingSpec(
                id = "listening_stats",
                itemKey = "item_listening_stats",
                titleRes = R.string.presentation_batch_g_stats_title,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.Stats.createRoute(),
                type = SettingType.ACTION,
                keywordsStatic = listOf(
                    "stats", "statistics", "listening", "history", "habits", "top songs", "most played", "heavy rotation"
                ),
                onAction = { it.navigateSafely(Screen.Stats.createRoute()) }
            ),
            // An action for the same reason: the recap hub declares no highlightKey argument.
            SettingSpec(
                id = "recap_hub",
                itemKey = "item_recap_hub",
                titleRes = R.string.recap_hub_title,
                subtitleRes = R.string.recap_hub_search_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.RecapHub.route,
                type = SettingType.ACTION,
                keywordsStatic = listOf(
                    "recap", "wrapped", "year in review", "monthly recap", "yearly recap", "cadence",
                    "story", "slides", "auto advance", "colors", "artwork", "mix", "playlist"
                ),
                onAction = { it.navigateSafely(Screen.RecapHub.route) }
            ),
            SettingSpec(
                id = "library_min_duration",
                itemKey = "item_library_min_duration",
                titleRes = R.string.setcat_min_song_duration,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("duration", "short songs", "filter", "seconds", "length")
            ),
            SettingSpec(
                id = "library_min_tracks",
                itemKey = "item_library_min_tracks",
                titleRes = R.string.setcat_min_tracks_per_album,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("tracks", "album", "filter", "singles")
            ),
            SettingSpec(
                id = "library_min_artist_tracks",
                itemKey = "item_library_min_artist_tracks",
                titleRes = R.string.setcat_min_tracks_per_artist,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("tracks", "artist", "filter", "songs")
            ),
            SettingSpec(
                id = "library_album_art_cache",
                itemKey = "item_library_album_art_cache",
                titleRes = R.string.setcat_album_art_cache_limit,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("cache", "storage", "album art", "artwork", "size", "space")
            ),
            SettingSpec(
                id = "library_refresh",
                itemKey = "item_library_refresh",
                titleRes = R.string.presentation_batch_f_refresh_library_title,
                subtitleRes = R.string.presentation_batch_f_refresh_library_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.ACTION,
                keywordsStatic = listOf("scan", "rescan", "sync", "refresh", "rebuild", "database")
            ),
            SettingSpec(
                id = "library_m3u_sync",
                itemKey = "item_library_m3u_sync",
                titleRes = R.string.setcat_m3u_sync_title,
                subtitleRes = R.string.setcat_m3u_sync_disabled_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("m3u", "m3u8", "playlist", "sync", "folder", "import", "export")
            ),
            SettingSpec(
                id = "library_m3u_sync_now",
                itemKey = "item_library_m3u_sync_now",
                titleRes = R.string.setcat_m3u_sync_now_title,
                subtitleRes = R.string.setcat_m3u_sync_now_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.ACTION,
                keywordsStatic = listOf("m3u", "playlist", "sync now", "reconcile")
            ),
            SettingSpec(
                id = "library_smart_mix_history",
                itemKey = "item_library_smart_mix_history",
                titleRes = R.string.setcat_smart_mix_history_title,
                subtitleRes = R.string.setcat_smart_mix_history_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.ACTION,
                keywordsStatic = listOf("smart mix", "mix", "history", "clear", "recent requests", "historial", "borrar")
            ),
            SettingSpec(
                id = "library_auto_scan_lrc",
                itemKey = "item_library_auto_scan_lrc",
                titleRes = R.string.setcat_auto_scan_lrc_title,
                subtitleRes = R.string.setcat_auto_scan_lrc_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("lrc", "lyrics", "file", "scan"),
                getValue = { it.autoScanLrcFiles },
                onToggle = { viewModel, checked -> viewModel.setAutoScanLrcFiles(checked) }
            ),
            SettingSpec(
                id = "library_folder_album_art",
                itemKey = "item_library_folder_album_art",
                titleRes = R.string.setcat_folder_album_art_title,
                subtitleRes = R.string.setcat_folder_album_art_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                // Navigates instead of toggling in place: enabling needs a READ_MEDIA_IMAGES
                // prompt, which only the settings screen can launch.
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "cover", "cover.jpg", "folder.jpg", "album art", "artwork", "image", "folder",
                    "artist", "artist.jpg", "artist.png", "band.jpg", "band.png", "artist photo"
                )
            ),
            SettingSpec(
                id = "library_cue_sheets",
                itemKey = "item_library_cue_sheets",
                titleRes = R.string.setcat_cue_sheets_title,
                subtitleRes = R.string.setcat_cue_sheets_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "cue", "cue sheet", "album image", "single file", "split tracks", "folder",
                    "flac", "wav", "tracks"
                )
            ),
            SettingSpec(
                id = "library_find_duplicates",
                itemKey = "item_library_find_duplicates",
                titleRes = R.string.setcat_find_duplicates_title,
                subtitleRes = R.string.setcat_find_duplicates_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.Duplicates.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("duplicate", "cleanup", "copies", "same song")
            ),
            SettingSpec(
                id = "library_external_lyrics",
                itemKey = "item_library_external_lyrics",
                titleRes = R.string.setcat_external_lyrics_title,
                subtitleRes = R.string.setcat_external_lyrics_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("lrclib", "online lyrics", "fetch", "internet", "download lyrics"),
                getValue = { it.externalLyricsEnabled },
                onToggle = { viewModel, checked -> viewModel.setExternalLyricsEnabled(checked) }
            ),
            SettingSpec(
                id = "library_external_artist_images",
                itemKey = "item_library_external_artist_images",
                titleRes = R.string.setcat_external_artist_images_title,
                subtitleRes = R.string.setcat_external_artist_images_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.SettingsCategory.createRoute("library"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("deezer", "artist image", "artwork", "photos", "pictures"),
                getValue = { it.externalArtistImagesEnabled },
                onToggle = { viewModel, checked -> viewModel.setExternalArtistImagesEnabled(checked) }
            ),

            // --- LYRICS SUBSCREEN (grouped under Playback) ---
            SettingSpec(
                id = "playback_lyrics_subscreen",
                itemKey = "item_playback_lyrics_subscreen",
                titleRes = R.string.setcat_lyrics_title,
                subtitleRes = R.string.setcat_lyrics_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("lyrics", "words", "text", "font", "lrc", "synced lyrics")
            ),
            SettingSpec(
                id = "lyrics_font_size",
                itemKey = "item_lyrics_font_size",
                titleRes = R.string.setcat_lyrics_font_size_title,
                subtitleRes = R.string.setcat_lyrics_font_size_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("lyrics size", "text size", "font size", "bigger lyrics", "accessibility")
            ),
            SettingSpec(
                id = "lyrics_upcoming_look",
                itemKey = "item_lyrics_upcoming_look",
                titleRes = R.string.lyrics_typography_upcoming_section,
                subtitleRes = R.string.lyrics_typography_search_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("lyrics font", "bold", "weight", "outline", "typeface", "lyrics size")
            ),
            SettingSpec(
                id = "lyrics_current_look",
                itemKey = "item_lyrics_current_look",
                titleRes = R.string.lyrics_typography_current_section,
                subtitleRes = R.string.lyrics_typography_search_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("lyrics font", "bold", "weight", "outline", "typeface", "lyrics size")
            ),
            SettingSpec(
                id = "lyrics_current_size",
                itemKey = "item_lyrics_current_size",
                titleRes = R.string.lyrics_typography_extra_size_title,
                subtitleRes = R.string.lyrics_typography_extra_size_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("lyrics font", "bold", "weight", "outline", "typeface", "lyrics size")
            ),
            SettingSpec(
                id = "lyrics_word_highlight",
                itemKey = "item_lyrics_word_highlight",
                titleRes = R.string.lyrics_highlight_style_title,
                subtitleRes = R.string.lyrics_highlight_style_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("karaoke", "word highlight", "gradient", "sweep", "fade", "word by word")
            ),
            SettingSpec(
                id = "lyrics_duet_layout",
                itemKey = "item_lyrics_duet_layout",
                titleRes = R.string.lyrics_duet_layout_title,
                subtitleRes = R.string.lyrics_duet_layout_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("duet", "singer", "voices", "v1", "v2", "alignment"),
                getValue = { it.lyricsDuetLayoutEnabled },
                onToggle = { viewModel, checked -> viewModel.setLyricsDuetLayoutEnabled(checked) }
            ),
            SettingSpec(
                id = "lyrics_background_vocals",
                itemKey = "item_lyrics_background_vocals",
                titleRes = R.string.lyrics_background_vocals_title,
                subtitleRes = R.string.lyrics_background_vocals_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("background vocals", "backing vocals", "bg", "adlib", "harmony"),
                getValue = { it.showLyricsBackgroundVocals },
                onToggle = { viewModel, checked -> viewModel.setShowLyricsBackgroundVocals(checked) }
            ),
            SettingSpec(
                id = "lyrics_on_player",
                itemKey = "item_lyrics_on_player",
                titleRes = R.string.lyrics_on_player_title,
                subtitleRes = R.string.lyrics_on_player_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("now playing", "current line", "inline lyrics", "karaoke"),
                getValue = { it.showLyricsOnPlayer },
                onToggle = { viewModel, checked -> viewModel.setShowLyricsOnPlayer(checked) }
            ),
            SettingSpec(
                id = "lyrics_keep_screen_on",
                itemKey = "item_lyrics_keep_screen_on",
                titleRes = R.string.setting_lyrics_keep_screen_on_title,
                subtitleRes = R.string.setting_lyrics_keep_screen_on_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("screen", "awake", "sleep", "timeout", "display on"),
                getValue = { it.lyricsAlwaysKeepScreenOn },
                onToggle = { viewModel, checked -> viewModel.setLyricsAlwaysKeepScreenOn(checked) }
            ),
            SettingSpec(
                id = "lyrics_animated_blur",
                itemKey = "item_lyrics_animated_blur",
                titleRes = R.string.presentation_batch_f_exp_lyric_blur_title,
                subtitleRes = R.string.presentation_batch_f_exp_lyric_blur_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("lyrics blur", "animated blur", "depth of field", "blur strength"),
                getValue = { it.animatedLyricsBlurEnabled },
                onToggle = { viewModel, checked -> viewModel.setAnimatedLyricsBlurEnabled(checked) }
            ),
            SettingSpec(
                id = "lyrics_source_priority",
                itemKey = "item_lyrics_source_priority",
                titleRes = R.string.setcat_lyrics_source_priority_label,
                subtitleRes = R.string.setcat_lyrics_source_priority_desc,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("lyrics source", "embedded", "online", "priority", "lrc", "lrclib")
            ),
            SettingSpec(
                id = "lyrics_embedded_fallback",
                itemKey = "item_lyrics_embedded_fallback",
                titleRes = R.string.settings_lyrics_embedded_fallback_title,
                subtitleRes = R.string.settings_lyrics_embedded_fallback_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("embedded lyrics", "unreadable lyrics", "broken lyrics", "online", "ask", "ttml")
            ),
            SettingSpec(
                id = "lyrics_reset_imported",
                itemKey = "item_lyrics_reset_imported",
                titleRes = R.string.setcat_reset_imported_lyrics_title,
                subtitleRes = R.string.setcat_reset_imported_lyrics_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.LyricsSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("reset lyrics", "imported lyrics", "clear", "remove", "delete lyrics")
            ),

            // --- ACCOUNTS (grouped under Library) ---
            SettingSpec(
                id = "accounts_hub",
                itemKey = "item_accounts_hub",
                titleRes = R.string.settings_accounts_row_title,
                subtitleRes = R.string.settings_accounts_row_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.Accounts.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "accounts", "navidrome", "jellyfin", "subsonic", "streaming",
                    "server", "login", "favorites", "favourites", "sync"
                )
            ),
            // An action because the Navidrome dashboard declares no highlightKey argument.
            SettingSpec(
                id = "navidrome_play_queue_sync",
                itemKey = "item_navidrome_play_queue_sync",
                titleRes = R.string.subsonic_play_queue_sync_title,
                subtitleRes = R.string.subsonic_play_queue_sync_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.NavidromeDashboard.route,
                type = SettingType.ACTION,
                keywordsStatic = listOf(
                    "play queue", "queue", "resume", "continue", "navidrome", "subsonic", "server", "sync"
                ),
                onAction = { it.navigateSafely(Screen.NavidromeDashboard.route) }
            ),
            // Rows of the Navidrome / Subsonic streaming quality page.
            SettingSpec(
                id = "navidrome_streaming_unmetered",
                itemKey = NavidromeStreamingSettingKeys.UNMETERED,
                titleRes = R.string.navidrome_streaming_unmetered_section,
                subtitleRes = R.string.navidrome_streaming_search_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.NavidromeStreamingSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "streaming quality", "transcoding", "transcode", "bitrate", "wifi", "wi-fi",
                    "opus", "mp3", "aac", "navidrome", "subsonic", "original quality"
                )
            ),
            SettingSpec(
                id = "navidrome_streaming_metered",
                itemKey = NavidromeStreamingSettingKeys.METERED,
                titleRes = R.string.navidrome_streaming_metered_section,
                subtitleRes = R.string.navidrome_streaming_search_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.NavidromeStreamingSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "mobile data", "cellular", "metered", "data saver", "transcoding", "bitrate",
                    "opus", "streaming quality", "navidrome", "subsonic"
                )
            ),
            SettingSpec(
                id = "navidrome_streaming_download",
                itemKey = NavidromeStreamingSettingKeys.DOWNLOAD,
                titleRes = R.string.navidrome_streaming_download_section,
                subtitleRes = R.string.navidrome_streaming_search_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.NavidromeStreamingSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "download quality", "offline", "transcoding", "bitrate", "navidrome", "subsonic"
                )
            ),
            SettingSpec(
                id = "youtube_music",
                itemKey = YouTubeMusicSettingKeys.ENABLED,
                titleRes = R.string.youtube_music,
                subtitleRes = R.string.youtube_provider_subtitle_off,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.YouTubeMusicSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("youtube", "yt music", "ytm", "online", "stream", "station", "radio", "beta")
            ),
            SettingSpec(
                id = "youtube_music_account",
                itemKey = YouTubeMusicSettingKeys.ACCOUNT,
                titleRes = R.string.youtube_account_search_title,
                subtitleRes = R.string.youtube_account_sign_in_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.YouTubeMusicSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("youtube", "google", "account", "login", "sign in", "log in", "sign out", "channel")
            ),
            SettingSpec(
                id = "youtube_music_quality",
                itemKey = YouTubeMusicSettingKeys.QUALITY,
                titleRes = R.string.youtube_settings_quality,
                subtitleRes = R.string.youtube_music,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.YouTubeMusicSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "youtube", "streaming quality", "bitrate", "mobile data", "cellular", "data saver", "wifi", "wi-fi"
                )
            ),
            SettingSpec(
                id = "cloud_downloads",
                itemKey = "item_cloud_downloads",
                titleRes = R.string.cloud_downloads_title,
                subtitleRes = R.string.cloud_downloads_settings_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.CloudDownloads.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("downloads", "offline", "cloud", "storage", "navidrome", "jellyfin")
            ),
            SettingSpec(
                id = "cloud_downloads_location",
                itemKey = "item_cloud_downloads_location",
                titleRes = R.string.download_location_title,
                subtitleRes = R.string.download_location_search_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.CloudDownloads.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "sd card", "memory card", "usb", "external storage", "internal storage", "move downloads", "offline"
                )
            ),
            SettingSpec(
                id = "accounts_listenbrainz",
                itemKey = "item_accounts_listenbrainz",
                titleRes = R.string.accounts_listenbrainz_title,
                subtitleRes = R.string.accounts_listenbrainz_search_subtitle,
                category = SettingsCategory.LIBRARY,
                subscreenRoute = Screen.Accounts.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("scrobble", "scrobbling", "listens", "maloja", "last.fm", "history")
            ),

            // --- APPEARANCE CATEGORY ---
            SettingSpec(
                id = "appearance_home_sections",
                itemKey = "item_appearance_home_sections",
                titleRes = R.string.home_sections_title,
                subtitleRes = R.string.home_sections_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("home", "sections", "reorder", "hide", "customize")
            ),
            SettingSpec(
                id = "appearance_app_language",
                itemKey = "item_appearance_app_language",
                titleRes = R.string.setcat_app_language_label,
                subtitleRes = R.string.setcat_app_language_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("language", "locale", "translation", "english", "region")
            ),
            SettingSpec(
                id = "appearance_app_theme",
                itemKey = "item_appearance_app_theme",
                titleRes = R.string.setcat_app_theme_label,
                subtitleRes = R.string.setcat_app_theme_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("dark mode", "light mode", "theme", "system", "night")
            ),
            SettingSpec(
                id = "appearance_theme_preset",
                itemKey = "item_appearance_theme_preset",
                titleRes = R.string.setcat_theme_preset_label,
                subtitleRes = R.string.theme_presets_description,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("amoled", "black", "oled", "true black", "dark", "theme", "preset")
            ),
            SettingSpec(
                id = "appearance_app_icon",
                itemKey = "item_appearance_app_icon",
                titleRes = R.string.app_icon_title,
                subtitleRes = R.string.app_icon_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "icon", "launcher", "home screen", "app icon", "logo", "monochrome", "amoled", "retro", "vinyl"
                )
            ),
            SettingSpec(
                id = "appearance_system_font",
                itemKey = "item_appearance_system_font",
                titleRes = R.string.setcat_system_font_title,
                subtitleRes = R.string.setcat_system_font_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("font", "typeface", "text", "system"),
                getValue = { it.interfaceAppearance.useSystemFont },
                onToggle = { viewModel, checked -> viewModel.setUseSystemFont(checked) }
            ),
            SettingSpec(
                id = "appearance_title_font",
                itemKey = "item_appearance_title_font",
                titleRes = R.string.title_fonts_title,
                subtitleRes = R.string.title_fonts_description,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("font", "title", "typeface", "heading", "serif")
            ),
            SettingSpec(
                id = "appearance_interface_scale",
                itemKey = "item_appearance_interface_scale",
                titleRes = R.string.setcat_interface_scale_title,
                subtitleRes = R.string.setcat_interface_scale_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("scale", "size", "display", "zoom")
            ),
            SettingSpec(
                id = "appearance_global_now_playing_theme",
                itemKey = "item_appearance_global_now_playing_theme",
                titleRes = R.string.setcat_global_now_playing_theme_title,
                subtitleRes = R.string.setcat_global_now_playing_theme_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf(
                    "now playing", "album art", "dynamic colors", "app theme", "palette"
                ),
                getValue = { it.globalNowPlayingThemeEnabled },
                onToggle = { viewModel, checked ->
                    viewModel.setGlobalNowPlayingThemeEnabled(checked)
                }
            ),
            SettingSpec(
                id = "appearance_smooth_corners",
                itemKey = "item_appearance_smooth_corners",
                titleRes = R.string.setcat_smooth_corners_title,
                subtitleRes = R.string.setcat_smooth_corners_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("corners", "shape", "rounded", "squircle", "performance")
            ),
            SettingSpec(
                id = "appearance_show_scrollbar",
                itemKey = "item_appearance_show_scrollbar",
                titleRes = R.string.setcat_show_scrollbar_title,
                subtitleRes = R.string.setcat_show_scrollbar_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("scrollbar", "scroll", "fast scroll", "bar"),
                getValue = { it.showScrollbar },
                onToggle = { viewModel, checked -> viewModel.setShowScrollbar(checked) }
            ),
            SettingSpec(
                id = "appearance_blur_settings",
                itemKey = "item_appearance_blur_settings",
                titleRes = R.string.blur_settings_title,
                subtitleRes = R.string.blur_settings_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("blur", "background", "transparency", "frosted", "effects")
            ),
            // Rows of the blur settings page.
            SettingSpec(
                id = "appearance_blur_effects",
                itemKey = "item_appearance_blur_effects",
                titleRes = R.string.blur_settings_use_blur_effects,
                subtitleRes = R.string.blur_settings_use_blur_effects_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.BlurSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("blur", "disable blur", "performance", "battery", "effects"),
                getValue = { it.blurPreferences.blurEnabled },
                onToggle = { viewModel, checked -> viewModel.setBlurEnabled(checked) }
            ),
            SettingSpec(
                id = "appearance_player_expansion_blur",
                itemKey = "item_appearance_player_expansion_blur",
                titleRes = R.string.blur_settings_player_expansion_title,
                subtitleRes = R.string.blur_settings_player_expansion_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.BlurSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("blur", "player", "expand", "open player", "background"),
                isAvailable = { it.blurPreferences.blurEnabled },
                getValue = { it.blurPreferences.playerExpansionBlur },
                onToggle = { viewModel, checked -> viewModel.setPlayerExpansionBlur(checked) }
            ),
            SettingSpec(
                id = "appearance_navigation_blur",
                itemKey = "item_appearance_navigation_blur",
                titleRes = R.string.blur_settings_navigation_title,
                subtitleRes = R.string.blur_settings_navigation_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.BlurSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("blur", "navigation", "transition", "back gesture", "screen behind"),
                isAvailable = { it.blurPreferences.blurEnabled },
                getValue = { it.blurPreferences.navigationBlur },
                onToggle = { viewModel, checked -> viewModel.setNavigationBlur(checked) }
            ),
            SettingSpec(
                id = "appearance_bottom_sheet_blur",
                itemKey = "item_appearance_bottom_sheet_blur",
                titleRes = R.string.sheet_blur_title,
                subtitleRes = R.string.sheet_blur_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.BlurSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("blur", "bottom sheet", "panel", "menu"),
                isAvailable = { it.blurPreferences.blurEnabled },
                getValue = { it.blurPreferences.bottomSheetBlur },
                onToggle = { viewModel, checked -> viewModel.setBottomSheetBlur(checked) }
            ),
            SettingSpec(
                id = "appearance_nav_bar_blur",
                itemKey = "item_appearance_nav_bar_blur",
                titleRes = R.string.sheet_blur_nav_bar_title,
                subtitleRes = R.string.sheet_blur_nav_bar_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.BlurSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("blur", "navigation bar", "navbar", "transparent"),
                isAvailable = { it.blurPreferences.blurEnabled },
                getValue = { it.blurPreferences.navBarBlur },
                onToggle = { viewModel, checked -> viewModel.setNavBarBlur(checked) }
            ),
            SettingSpec(
                id = "appearance_visualizer",
                itemKey = "item_appearance_visualizer",
                titleRes = R.string.visualizer_title,
                subtitleRes = R.string.visualizer_settings_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("visualizer", "spectrum", "equalizer bars", "animation", "full screen")
            ),
            SettingSpec(
                id = "appearance_now_playing",
                itemKey = "item_appearance_now_playing",
                titleRes = R.string.setcat_now_playing,
                subtitleRes = R.string.now_playing_settings_entry_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("now playing", "player", "full screen player", "player settings")
            ),
            // Rows of the Now Playing settings page.
            SettingSpec(
                id = "appearance_player_theme",
                itemKey = "item_appearance_player_theme",
                titleRes = R.string.setcat_player_theme_label,
                subtitleRes = R.string.setcat_player_theme_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NowPlayingSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("player theme", "album art", "dynamic colors", "now playing")
            ),
            SettingSpec(
                id = "appearance_player_cover_background",
                itemKey = "item_appearance_player_cover_background",
                titleRes = R.string.setting_player_cover_background_title,
                subtitleRes = R.string.setting_player_cover_background_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NowPlayingSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("blur", "blurred background", "cover art", "album art", "now playing"),
                isAvailable = { it.blurPreferences.blurEnabled },
                getValue = { it.blurPreferences.playerCoverBackground },
                onToggle = { viewModel, checked -> viewModel.setPlayerCoverBackground(checked) }
            ),
            SettingSpec(
                id = "appearance_show_player_file_info",
                itemKey = "item_appearance_show_player_file_info",
                titleRes = R.string.setcat_show_player_file_info_title,
                subtitleRes = R.string.setcat_show_player_file_info_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NowPlayingSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("codec", "bitrate", "sample rate", "file info", "format"),
                getValue = { it.showPlayerFileInfo },
                onToggle = { viewModel, checked -> viewModel.setShowPlayerFileInfo(checked) }
            ),
            SettingSpec(
                id = "now_playing_play_pause_shape",
                itemKey = "item_now_playing_play_pause_shape",
                titleRes = R.string.setting_play_pause_shape_title,
                subtitleRes = R.string.setting_play_pause_shape_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NowPlayingSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("play button", "pause button", "shape", "cookie", "spin", "morph")
            ),
            SettingSpec(
                id = "now_playing_play_pause_color",
                itemKey = "item_now_playing_play_pause_color",
                titleRes = R.string.setting_play_pause_matches_skip_title,
                subtitleRes = R.string.setting_play_pause_matches_skip_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NowPlayingSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("play button", "pause button", "color", "colour"),
                getValue = { it.nowPlayingControls.playPauseMatchesSkip },
                onToggle = { viewModel, checked -> viewModel.setPlayPauseMatchesSkip(checked) }
            ),
            SettingSpec(
                id = "now_playing_player_layout",
                itemKey = "item_now_playing_player_layout",
                titleRes = R.string.player_layout_title,
                subtitleRes = R.string.player_layout_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NowPlayingSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("layout", "expressive", "square cover", "full screen cover", "edge to edge")
            ),
            SettingSpec(
                id = "now_playing_player_buttons",
                itemKey = "item_now_playing_player_buttons",
                titleRes = R.string.setting_player_buttons_title,
                subtitleRes = R.string.setting_player_buttons_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NowPlayingSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "buttons", "toolbar", "reorder", "hide", "customize", "shuffle", "repeat", "favorite",
                    "lyrics", "queue", "sleep timer", "equalizer"
                )
            ),
            SettingSpec(
                id = "now_playing_mini_player_progress",
                itemKey = "item_now_playing_mini_player_progress",
                titleRes = R.string.setting_mini_player_progress_title,
                subtitleRes = R.string.setting_mini_player_progress_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NowPlayingSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("mini player", "progress", "ring", "fill", "line", "bar")
            ),
            SettingSpec(
                id = "now_playing_cover_double_tap_seek",
                itemKey = "item_now_playing_cover_double_tap_seek",
                titleRes = R.string.setting_cover_double_tap_seek_title,
                subtitleRes = R.string.setting_cover_double_tap_seek_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NowPlayingSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("double tap", "artwork", "cover", "seek", "rewind", "fast forward", "gesture"),
                getValue = { it.nowPlayingControls.coverDoubleTapSeek },
                onToggle = { viewModel, checked -> viewModel.setCoverDoubleTapSeek(checked) }
            ),
            SettingSpec(
                id = "appearance_palette_style",
                itemKey = "item_appearance_palette_style",
                titleRes = R.string.setcat_album_art_palette_title,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.PaletteStyle.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("palette", "color", "monet", "material you", "accent", "album colors")
            ),
            SettingSpec(
                id = "appearance_carousel_style",
                itemKey = "item_appearance_carousel_style",
                titleRes = R.string.setcat_carousel_style_label,
                subtitleRes = R.string.setcat_carousel_style_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NowPlayingSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("carousel", "peek", "album covers", "swipe")
            ),
            SettingSpec(
                id = "appearance_seekbar_style",
                itemKey = "item_appearance_seekbar_style",
                titleRes = R.string.seekbar_style_label,
                subtitleRes = R.string.seekbar_style_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NowPlayingSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("seekbar", "seek bar", "progress bar", "waveform", "wavy", "flat", "slider")
            ),
            SettingSpec(
                id = "appearance_collage_pattern",
                itemKey = "item_appearance_collage_pattern",
                titleRes = R.string.setcat_collage_pattern_label,
                subtitleRes = R.string.setcat_collage_pattern_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("collage", "home", "your mix", "pattern", "grid", "shapes")
            ),
            // Rows of the collage page. createRoute(), not .route: the raw route already ends
            // in "?highlightKey={highlightKey}".
            SettingSpec(
                id = "collage_style",
                itemKey = "item_collage_style",
                titleRes = R.string.collage_settings_styles_section,
                subtitleRes = R.string.collage_settings_styles_summary,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.CollageSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("collage style", "shapes", "cookie", "orbit", "flux", "seesaw", "your mix")
            ),
            SettingSpec(
                id = "collage_motion",
                itemKey = "item_collage_motion",
                titleRes = R.string.collage_settings_motion_section,
                subtitleRes = R.string.collage_motion_summary,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.CollageSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("collage motion", "animation", "spin", "still", "lively", "gentle")
            ),
            SettingSpec(
                id = "collage_spacing",
                itemKey = "item_collage_spacing",
                titleRes = R.string.collage_settings_spacing_section,
                subtitleRes = R.string.collage_spacing_summary,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.CollageSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("collage spacing", "gap", "snug", "balanced", "airy")
            ),
            SettingSpec(
                id = "appearance_collage_auto_rotate",
                itemKey = "item_appearance_collage_auto_rotate",
                titleRes = R.string.setcat_auto_rotate_patterns_title,
                subtitleRes = R.string.setcat_auto_rotate_patterns_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.CollageSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("rotate", "collage", "cycle", "shuffle patterns"),
                getValue = { it.collageAutoRotate },
                onToggle = { viewModel, checked -> viewModel.setCollageAutoRotate(checked) }
            ),
            SettingSpec(
                id = "appearance_album_card_style",
                itemKey = "item_appearance_album_card_style",
                titleRes = R.string.album_card_style_title,
                subtitleRes = R.string.album_card_style_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("album cards", "album grid", "cover", "gradient", "fade", "square")
            ),
            SettingSpec(
                id = "appearance_navbar_style",
                itemKey = "item_appearance_navbar_style",
                titleRes = R.string.setcat_navbar_style_label,
                subtitleRes = R.string.setcat_navbar_style_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NavBarStyleSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("navbar", "navigation bar", "full width", "bottom bar", "expressive", "floating", "pill", "collapse", "scroll")
            ),
            SettingSpec(
                id = "appearance_navbar_compact",
                itemKey = "item_appearance_navbar_compact",
                titleRes = R.string.setcat_compact_mode_title,
                subtitleRes = R.string.setcat_compact_mode_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NavBarStyleSettings.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("compact", "navbar", "icons", "height", "small"),
                getValue = { it.navBarCompactMode },
                onToggle = { viewModel, checked -> viewModel.setNavBarCompactMode(checked) }
            ),
            SettingSpec(
                id = "appearance_navbar_corner",
                itemKey = "item_appearance_navbar_corner",
                titleRes = R.string.setcat_navbar_corner_title,
                subtitleRes = R.string.setcat_navbar_corner_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.NavBarStyleSettings.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("corner radius", "rounded", "navbar", "roundness")
            ),
            SettingSpec(
                id = "appearance_immersive_lyrics",
                itemKey = "item_appearance_immersive_lyrics",
                titleRes = R.string.setcat_immersive_lyrics_title,
                subtitleRes = R.string.setcat_immersive_lyrics_subtitle,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("immersive", "lyrics", "fullscreen", "auto hide", "controls"),
                getValue = { it.immersiveLyricsEnabled },
                onToggle = { viewModel, checked -> viewModel.setImmersiveLyricsEnabled(checked) }
            ),
            // Shown only while immersive lyrics is on.
            SettingSpec(
                id = "appearance_lyrics_auto_hide_delay",
                itemKey = "item_appearance_lyrics_auto_hide_delay",
                titleRes = R.string.setcat_auto_hide_delay_label,
                subtitleRes = R.string.setcat_auto_hide_delay_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("auto hide", "delay", "timeout", "lyrics", "controls"),
                isAvailable = { it.immersiveLyricsEnabled },
                parentId = "appearance_immersive_lyrics"
            ),
            SettingSpec(
                id = "appearance_default_tab",
                itemKey = "item_appearance_default_tab",
                titleRes = R.string.setcat_default_tab_label,
                subtitleRes = R.string.setcat_default_tab_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("launch", "start screen", "default tab", "startup")
            ),
            SettingSpec(
                id = "appearance_library_navigation",
                itemKey = "item_appearance_library_navigation",
                titleRes = R.string.setcat_library_navigation_label,
                subtitleRes = R.string.setcat_library_navigation_desc,
                category = SettingsCategory.APPEARANCE,
                subscreenRoute = Screen.SettingsCategory.createRoute("appearance"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("library tabs", "pill", "navigation mode", "tab row")
            ),

            // --- PLAYBACK CATEGORY ---
            SettingSpec(
                id = "playback_keep_playing",
                itemKey = "item_playback_keep_playing",
                titleRes = R.string.setcat_keep_playing_label,
                subtitleRes = R.string.setcat_keep_playing_desc,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("background", "close app", "swipe away", "recents", "keep playing"),
                getValue = { it.keepPlayingInBackground },
                onToggle = { viewModel, checked -> viewModel.setKeepPlayingInBackground(checked) }
            ),
            SettingSpec(
                id = "playback_battery_optimization",
                itemKey = "item_playback_battery_optimization",
                titleRes = R.string.setcat_battery_optimization_title,
                subtitleRes = R.string.setcat_battery_optimization_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.ACTION,
                keywordsStatic = listOf("battery", "optimization", "doze", "background", "killed", "interrupted")
            ),
            SettingSpec(
                id = "playback_keep_screen_awake",
                itemKey = "item_playback_keep_screen_awake",
                titleRes = R.string.setcat_keep_screen_awake_title,
                subtitleRes = R.string.setcat_keep_screen_awake_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf(
                    "screen", "awake", "display", "driving", "sleep", "lock"
                ),
                getValue = { it.keepScreenAwakeWhilePlaying },
                onToggle = { viewModel, checked ->
                    viewModel.setKeepScreenAwakeWhilePlaying(checked)
                }
            ),
            SettingSpec(
                id = "playback_replaygain",
                itemKey = "item_playback_replaygain",
                titleRes = R.string.setcat_replaygain_enable_title,
                subtitleRes = R.string.setcat_replaygain_enable_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("replaygain", "volume", "normalization", "gain", "loudness"),
                getValue = { it.replayGainEnabled },
                onToggle = { viewModel, checked -> viewModel.setReplayGainEnabled(checked) }
            ),
            // Shown only while ReplayGain is on.
            SettingSpec(
                id = "playback_gain_mode",
                itemKey = "item_playback_gain_mode",
                titleRes = R.string.setcat_gain_mode_label,
                subtitleRes = R.string.setcat_gain_mode_desc,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("gain mode", "replaygain", "album gain", "track gain", "normalization"),
                isAvailable = { it.replayGainEnabled },
                parentId = "playback_replaygain"
            ),
            SettingSpec(
                id = "playback_long_audio_resume",
                itemKey = "item_playback_long_audio_resume",
                titleRes = R.string.long_audio_resume_title,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("resume", "continue", "audiobook", "podcast", "position", "long")
            ),
            SettingSpec(
                id = "playback_surround_downmix",
                itemKey = "item_playback_surround_downmix",
                titleRes = R.string.surround_downmix_title,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("surround", "5.1", "7.1", "downmix", "dolby", "stereo")
            ),
            SettingSpec(
                id = "playback_loudness_analysis",
                itemKey = "item_playback_loudness_analysis",
                titleRes = R.string.engine_loudness_analysis_title,
                subtitleRes = R.string.engine_loudness_analysis_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("loudness", "ebu r128", "lufs", "scan", "analyze", "replaygain", "normalization", "untagged"),
                getValue = { it.loudnessAnalysisEnabled },
                onToggle = { viewModel, checked -> viewModel.setLoudnessAnalysisEnabled(checked) }
            ),
            // Shown only while loudness analysis is on.
            SettingSpec(
                id = "playback_loudness_scan_now",
                itemKey = "item_playback_loudness_scan_now",
                titleRes = R.string.engine_loudness_scan_now_title,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("loudness scan", "analyze now", "measure loudness", "lufs"),
                isAvailable = { it.loudnessAnalysisEnabled },
                parentId = "playback_loudness_analysis"
            ),
            SettingSpec(
                id = "playback_skip_silence",
                itemKey = "item_playback_skip_silence",
                titleRes = R.string.engine_skip_silence_title,
                subtitleRes = R.string.engine_skip_silence_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("silence", "skip", "gaps", "quiet", "trim"),
                getValue = { it.skipSilenceEnabled },
                onToggle = { viewModel, checked -> viewModel.setSkipSilenceEnabled(checked) }
            ),
            SettingSpec(
                id = "playback_rhythm_haptics",
                itemKey = "item_playback_rhythm_haptics",
                titleRes = R.string.engine_rhythm_haptics_title,
                subtitleRes = R.string.engine_rhythm_haptics_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                // A card: the switch is disabled on devices without haptic audio support.
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("haptics", "vibration", "vibrate", "rhythm", "beat")
            ),
            SettingSpec(
                id = "playback_headset_resume",
                itemKey = "item_playback_headset_resume",
                titleRes = R.string.setcat_headphones_resume_title,
                subtitleRes = R.string.setcat_headphones_resume_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("headphones", "bluetooth", "resume", "reconnect", "earbuds"),
                getValue = { it.resumeOnHeadsetReconnect },
                onToggle = { viewModel, checked -> viewModel.setResumeOnHeadsetReconnect(checked) }
            ),
            SettingSpec(
                // A card, not a switch: turning it on may need the Bluetooth permission prompt.
                id = "playback_bluetooth_autoplay",
                itemKey = "item_playback_bluetooth_autoplay",
                titleRes = R.string.setcat_bluetooth_autoplay_title,
                subtitleRes = R.string.setcat_bluetooth_autoplay_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("bluetooth", "autoplay", "auto play", "connect", "car", "headphones", "speaker")
            ),
            // Shown only while Bluetooth auto play is on.
            SettingSpec(
                id = "playback_bluetooth_autoplay_source",
                itemKey = "item_playback_bluetooth_autoplay_source",
                titleRes = R.string.setcat_bluetooth_autoplay_source_title,
                subtitleRes = R.string.setcat_bluetooth_autoplay_source_description,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("bluetooth", "autoplay", "source", "playlist", "last queue", "shuffle all"),
                isAvailable = { it.bluetoothAutoPlay },
                parentId = "playback_bluetooth_autoplay"
            ),
            SettingSpec(
                id = "playback_qs_tile_source",
                itemKey = "item_playback_qs_tile_source",
                titleRes = R.string.setcat_qs_tile_source_title,
                subtitleRes = R.string.setcat_qs_tile_hint,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("quick settings", "tile", "play music", "notification shade", "shortcut")
            ),
            SettingSpec(
                id = "playback_allow_automation",
                itemKey = "item_playback_allow_automation",
                titleRes = R.string.automation_allow_title,
                subtitleRes = R.string.automation_allow_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("automation", "tasker", "automate", "macrodroid", "intent", "broadcast", "routine"),
                getValue = { it.allowAutomationApps },
                onToggle = { viewModel, checked -> viewModel.setAllowAutomationApps(checked) }
            ),
            SettingSpec(
                id = "playback_crossfade",
                itemKey = "item_playback_crossfade",
                titleRes = R.string.setcat_crossfade_label,
                subtitleRes = R.string.setcat_crossfade_desc,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("crossfade", "fade", "transition", "smooth", "blend"),
                getValue = { it.isCrossfadeEnabled },
                onToggle = { viewModel, checked -> viewModel.setCrossfadeEnabled(checked) }
            ),
            // Shown only while crossfade is on.
            SettingSpec(
                id = "playback_crossfade_duration",
                itemKey = "item_playback_crossfade_duration",
                titleRes = R.string.setcat_crossfade_duration,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("crossfade", "duration", "seconds", "fade length", "transition time"),
                isAvailable = { it.isCrossfadeEnabled },
                parentId = "playback_crossfade"
            ),
            SettingSpec(
                id = "playback_smart_crossfade",
                itemKey = "item_playback_smart_crossfade",
                titleRes = R.string.setcat_smart_crossfade_title,
                subtitleRes = R.string.setcat_smart_crossfade_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("smart", "crossfade", "bpm", "tempo", "beat", "dj", "blend"),
                isAvailable = { it.isCrossfadeEnabled },
                parentId = "playback_crossfade",
                getValue = { it.smartCrossfadeEnabled },
                onToggle = { viewModel, checked -> viewModel.setSmartCrossfadeEnabled(checked) }
            ),
            SettingSpec(
                id = "playback_play_fade_duration",
                itemKey = "item_playback_play_fade_duration",
                titleRes = R.string.setcat_play_fade_duration,
                subtitleRes = R.string.setcat_play_fade_duration_desc,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "fade", "fade in", "play", "resume", "volume",
                    "disable fade", "instant", "duration"
                )
            ),
            SettingSpec(
                id = "playback_pause_fade_duration",
                itemKey = "item_playback_pause_fade_duration",
                titleRes = R.string.setcat_pause_fade_duration,
                subtitleRes = R.string.setcat_pause_fade_duration_desc,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "fade", "fade out", "pause", "volume",
                    "disable fade", "instant", "duration"
                )
            ),
            SettingSpec(
                id = "playback_speed",
                itemKey = "item_playback_speed",
                titleRes = R.string.setcat_playback_speed,
                subtitleRes = R.string.playback_speed_description,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "speed", "tempo", "rate", "faster", "slower",
                    "podcast", "audiobook", "custom", "exact"
                )
            ),
            SettingSpec(
                id = "playback_audio_output_mode",
                itemKey = "item_playback_audio_output_mode",
                titleRes = R.string.setcat_audio_output_mode_title,
                subtitleRes = R.string.setcat_audio_output_mode_description,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "audio", "output", "direct", "hifi", "high fidelity",
                    "pcm", "float", "quality", "lossless", "bit-perfect",
                    "bitperfect", "usb", "dac"
                )
            ),
            SettingSpec(
                id = "playback_persistent_shuffle",
                itemKey = "item_playback_persistent_shuffle",
                titleRes = R.string.setcat_persistent_shuffle_title,
                subtitleRes = R.string.setcat_persistent_shuffle_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("shuffle", "remember", "persist", "random"),
                getValue = { it.persistentShuffleEnabled },
                onToggle = { viewModel, checked -> viewModel.setPersistentShuffleEnabled(checked) }
            ),
            SettingSpec(
                id = "playback_shuffle_mode",
                itemKey = "item_playback_shuffle_mode",
                titleRes = R.string.shuffle_mode_title,
                subtitleRes = R.string.shuffle_mode_search_description,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("shuffle", "library", "queue", "all songs", "random", "mode")
            ),
            SettingSpec(
                id = "playback_shuffle_favor_liked",
                itemKey = "item_playback_shuffle_favor_liked",
                titleRes = R.string.shuffle_rule_favor_liked_title,
                subtitleRes = R.string.shuffle_rule_favor_liked_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("shuffle", "liked", "favorites", "weighted", "rules"),
                getValue = { it.shuffleFavorLiked },
                onToggle = { viewModel, checked -> viewModel.setShuffleFavorLiked(checked) }
            ),
            SettingSpec(
                id = "playback_shuffle_spread_artists",
                itemKey = "item_playback_shuffle_spread_artists",
                titleRes = R.string.shuffle_rule_spread_artists_title,
                subtitleRes = R.string.shuffle_rule_spread_artists_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("shuffle", "artist", "spread", "back to back", "repeat", "rules"),
                getValue = { it.shuffleSpreadArtists },
                onToggle = { viewModel, checked -> viewModel.setShuffleSpreadArtists(checked) }
            ),
            SettingSpec(
                id = "playback_search_continuous",
                itemKey = "item_playback_search_continuous",
                titleRes = R.string.search_continuous_playback,
                subtitleRes = R.string.search_continuous_playback_description,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("search", "continuous", "continue", "library", "queue", "results", "keep playing"),
                getValue = { it.searchContinuousPlayback },
                onToggle = { viewModel, checked -> viewModel.setSearchContinuousPlayback(checked) }
            ),
            SettingSpec(
                id = "playback_show_queue_history",
                itemKey = "item_playback_show_queue_history",
                titleRes = R.string.setcat_show_queue_history_title,
                subtitleRes = R.string.setcat_show_queue_history_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("queue", "history", "previous songs", "played"),
                getValue = { it.showQueueHistory },
                onToggle = { viewModel, checked -> viewModel.setShowQueueHistory(checked) }
            ),
            SettingSpec(
                id = "playback_circular_queue",
                itemKey = "item_playback_circular_queue",
                titleRes = R.string.settings_circular_queue_title,
                subtitleRes = R.string.settings_circular_queue_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("loop queue", "circular", "infinite", "queue", "wrap", "repeat", "start over"),
                getValue = { it.circularQueuePlayback },
                onToggle = { viewModel, checked -> viewModel.setCircularQueuePlayback(checked) }
            ),
            SettingSpec(
                id = "playback_keep_playing_similar",
                itemKey = "item_playback_keep_playing_similar",
                titleRes = R.string.settings_keep_playing_title,
                subtitleRes = R.string.settings_keep_playing_subtitle,
                category = SettingsCategory.PLAYBACK,
                subscreenRoute = Screen.SettingsCategory.createRoute("playback"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf(
                    "keep playing", "autoplay", "radio", "similar songs", "endless", "continue",
                    "end of queue", "navidrome", "subsonic", "mix",
                ),
                isAvailable = { !it.circularQueuePlayback },
                getValue = { it.keepPlayingSimilarSongs },
                onToggle = { viewModel, checked -> viewModel.setKeepPlayingSimilarSongs(checked) }
            ),

            // --- BEHAVIOR CATEGORY ---
            SettingSpec(
                id = "behavior_folder_back_gesture",
                itemKey = "item_behavior_folder_back_gesture",
                titleRes = R.string.setcat_folder_back_gesture_title,
                subtitleRes = R.string.setcat_folder_back_gesture_subtitle,
                category = SettingsCategory.BEHAVIOR,
                subscreenRoute = Screen.SettingsCategory.createRoute("behavior"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("back gesture", "folders", "navigation", "system back"),
                getValue = { it.folderBackGestureNavigation },
                onToggle = { viewModel, checked -> viewModel.setFolderBackGestureNavigation(checked) }
            ),
            SettingSpec(
                id = "behavior_tap_bg_closes",
                itemKey = "item_behavior_tap_bg_closes",
                titleRes = R.string.setcat_tap_bg_closes_title,
                subtitleRes = R.string.setcat_tap_bg_closes_subtitle,
                category = SettingsCategory.BEHAVIOR,
                subscreenRoute = Screen.SettingsCategory.createRoute("behavior"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("tap", "background", "close player", "gesture", "dismiss"),
                getValue = { it.tapBackgroundClosesPlayer },
                onToggle = { viewModel, checked -> viewModel.setTapBackgroundClosesPlayer(checked) }
            ),
            SettingSpec(
                id = "behavior_mini_swipe_skip",
                itemKey = "item_behavior_mini_swipe_skip",
                titleRes = R.string.setcat_mini_player_swipe_to_skip_title,
                subtitleRes = R.string.setcat_mini_player_swipe_to_skip_subtitle,
                category = SettingsCategory.BEHAVIOR,
                subscreenRoute = Screen.SettingsCategory.createRoute("behavior"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf(
                    "mini player", "miniplayer", "swipe", "skip", "next song", "previous song",
                    "swipe down", "dismiss", "gesture"
                ),
                getValue = { it.miniPlayerSwipeToSkip },
                onToggle = { viewModel, checked -> viewModel.setMiniPlayerSwipeToSkip(checked) }
            ),
            SettingSpec(
                id = "behavior_autoplay_skip",
                itemKey = "item_behavior_autoplay_skip",
                titleRes = R.string.setcat_autoplay_on_skip_title,
                subtitleRes = R.string.setcat_autoplay_on_skip_subtitle,
                category = SettingsCategory.BEHAVIOR,
                subscreenRoute = Screen.SettingsCategory.createRoute("behavior"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf(
                    "autoplay", "auto play", "skip", "next song", "previous song", "paused", "resume"
                ),
                getValue = { it.autoplayOnSkip },
                onToggle = { viewModel, checked -> viewModel.setAutoplayOnSkip(checked) }
            ),
            SettingSpec(
                id = "behavior_previous_button",
                itemKey = "item_behavior_previous_button",
                titleRes = R.string.setcat_previous_button_title,
                subtitleRes = R.string.setcat_previous_button_description,
                category = SettingsCategory.BEHAVIOR,
                subscreenRoute = Screen.SettingsCategory.createRoute("behavior"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "previous", "previous song", "previous track", "rewind", "back", "skip back",
                    "restart", "replay", "button"
                )
            ),
            SettingSpec(
                id = "behavior_chapter_skip",
                itemKey = "item_behavior_chapter_skip",
                titleRes = R.string.settings_chapter_skip_title,
                subtitleRes = R.string.settings_chapter_skip_subtitle,
                category = SettingsCategory.BEHAVIOR,
                subscreenRoute = Screen.SettingsCategory.createRoute("behavior"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf(
                    "chapter", "chapters", "audiobook", "podcast", "skip", "next", "previous", "button"
                ),
                getValue = { it.chapterSkipEnabled },
                onToggle = { viewModel, checked -> viewModel.setChapterSkipEnabled(checked) }
            ),
            SettingSpec(
                id = "behavior_swipe_to_queue",
                itemKey = "item_behavior_swipe_to_queue",
                titleRes = R.string.setcat_swipe_to_queue_title,
                subtitleRes = R.string.setcat_swipe_to_queue_description,
                category = SettingsCategory.BEHAVIOR,
                subscreenRoute = Screen.SettingsCategory.createRoute("behavior"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "swipe", "gesture", "queue", "add to queue", "play next", "play last", "song list", "playlist"
                )
            ),
            SettingSpec(
                id = "behavior_song_tap_action",
                itemKey = "item_behavior_song_tap_action",
                titleRes = R.string.setcat_song_tap_action_title,
                subtitleRes = R.string.setcat_song_tap_action_description,
                category = SettingsCategory.BEHAVIOR,
                subscreenRoute = Screen.SettingsCategory.createRoute("behavior"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "tap", "song tap", "play now", "play next", "add to queue", "play last", "ask",
                    "queue", "song list", "playlist"
                )
            ),
            SettingSpec(
                id = "behavior_song_menu",
                itemKey = "item_behavior_song_menu",
                titleRes = R.string.song_menu_title,
                subtitleRes = R.string.song_menu_subtitle,
                category = SettingsCategory.BEHAVIOR,
                subscreenRoute = Screen.SettingsCategory.createRoute("behavior"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "song options", "three dots", "context menu", "actions", "reorder", "hide",
                    "play next", "add to queue", "play last"
                )
            ),
            SettingSpec(
                id = "behavior_haptics",
                itemKey = "item_behavior_haptics",
                titleRes = R.string.setcat_haptic_feedback_title,
                subtitleRes = R.string.setcat_haptic_feedback_subtitle,
                category = SettingsCategory.BEHAVIOR,
                subscreenRoute = Screen.SettingsCategory.createRoute("behavior"),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("vibration", "haptic", "feedback", "buzz"),
                getValue = { it.hapticsEnabled },
                onToggle = { viewModel, checked -> viewModel.setHapticsEnabled(checked) }
            ),

            // --- BACKUP & RESTORE CATEGORY ---
            SettingSpec(
                id = "backup_export",
                itemKey = "item_backup_export",
                titleRes = R.string.setcat_export_backup_title,
                category = SettingsCategory.BACKUP_RESTORE,
                subscreenRoute = Screen.SettingsCategory.createRoute("backup_restore"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("backup", "export", "save", "pxpl", "transfer")
            ),
            SettingSpec(
                id = "backup_import",
                itemKey = "item_backup_import",
                titleRes = R.string.setcat_import_backup_title,
                subtitleRes = R.string.setcat_import_backup_subtitle,
                category = SettingsCategory.BACKUP_RESTORE,
                subscreenRoute = Screen.SettingsCategory.createRoute("backup_restore"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("restore", "import", "backup", "recover")
            ),

            // --- DEVELOPER CATEGORY ---
            SettingSpec(
                id = "developer_experimental",
                itemKey = "item_developer_experimental",
                titleRes = R.string.setcat_experimental_title,
                subtitleRes = R.string.setcat_experimental_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("experimental", "labs", "tweaks", "beta")
            ),
            // Rows of the experimental page.
            SettingSpec(
                id = "experimental_animated_lyrics",
                itemKey = "item_experimental_animated_lyrics",
                titleRes = R.string.presentation_batch_f_exp_animated_lyrics_title,
                subtitleRes = R.string.presentation_batch_f_exp_animated_lyrics_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("lyrics", "animation", "animated", "spring", "effects", "performance"),
                getValue = { it.useAnimatedLyrics },
                onToggle = { viewModel, checked -> viewModel.setUseAnimatedLyrics(checked) }
            ),
            SettingSpec(
                id = "experimental_delay_all",
                itemKey = "item_experimental_delay_all",
                titleRes = R.string.presentation_batch_f_exp_delay_everything_title,
                subtitleRes = R.string.presentation_batch_f_exp_delay_everything_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("player loading", "delay", "full player", "open player", "stutter", "lag"),
                getValue = { it.fullPlayerLoadingTweaks.delayAll },
                onToggle = { viewModel, checked -> viewModel.setDelayAllFullPlayerContent(checked) }
            ),
            // The parts can be delayed one by one only while "Delay everything" is off.
            SettingSpec(
                id = "experimental_delay_carousel",
                itemKey = "item_experimental_delay_carousel",
                titleRes = R.string.presentation_batch_f_exp_album_carousel_title,
                subtitleRes = R.string.presentation_batch_f_exp_album_carousel_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("player loading", "delay", "carousel", "album art"),
                isAvailable = { !it.fullPlayerLoadingTweaks.delayAll },
                parentId = "experimental_delay_all",
                getValue = { it.fullPlayerLoadingTweaks.delayAlbumCarousel },
                onToggle = { viewModel, checked -> viewModel.setDelayAlbumCarousel(checked) }
            ),
            SettingSpec(
                id = "experimental_delay_metadata",
                itemKey = "item_experimental_delay_metadata",
                titleRes = R.string.presentation_batch_f_exp_song_metadata_title,
                subtitleRes = R.string.presentation_batch_f_exp_song_metadata_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("player loading", "delay", "title", "artist"),
                isAvailable = { !it.fullPlayerLoadingTweaks.delayAll },
                parentId = "experimental_delay_all",
                getValue = { it.fullPlayerLoadingTweaks.delaySongMetadata },
                onToggle = { viewModel, checked -> viewModel.setDelaySongMetadata(checked) }
            ),
            SettingSpec(
                id = "experimental_delay_progress",
                itemKey = "item_experimental_delay_progress",
                titleRes = R.string.presentation_batch_f_exp_progress_bar_title,
                subtitleRes = R.string.presentation_batch_f_exp_progress_bar_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("player loading", "delay", "timeline", "seekbar"),
                isAvailable = { !it.fullPlayerLoadingTweaks.delayAll },
                parentId = "experimental_delay_all",
                getValue = { it.fullPlayerLoadingTweaks.delayProgressBar },
                onToggle = { viewModel, checked -> viewModel.setDelayProgressBar(checked) }
            ),
            SettingSpec(
                id = "experimental_delay_controls",
                itemKey = "item_experimental_delay_controls",
                titleRes = R.string.presentation_batch_f_exp_playback_controls_title,
                subtitleRes = R.string.presentation_batch_f_exp_playback_controls_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("player loading", "delay", "play button", "controls"),
                isAvailable = { !it.fullPlayerLoadingTweaks.delayAll },
                parentId = "experimental_delay_all",
                getValue = { it.fullPlayerLoadingTweaks.delayControls },
                onToggle = { viewModel, checked -> viewModel.setDelayControls(checked) }
            ),
            SettingSpec(
                id = "experimental_placeholders",
                itemKey = "item_experimental_placeholders",
                titleRes = R.string.presentation_batch_f_exp_use_placeholders_title,
                subtitleRes = R.string.presentation_batch_f_exp_use_placeholders_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("player loading", "placeholder", "skeleton", "layout"),
                getValue = { it.fullPlayerLoadingTweaks.showPlaceholders },
                onToggle = { viewModel, checked -> viewModel.setFullPlayerPlaceholders(checked) }
            ),
            // The choice between thresholds and the end of the drag; the threshold rows need the first.
            SettingSpec(
                id = "experimental_trigger_mode",
                itemKey = "item_experimental_trigger_mode",
                titleRes = R.string.presentation_batch_f_exp_step3_trigger_header,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("player loading", "trigger mode", "threshold", "drag release", "placeholder"),
                isAvailable = { it.fullPlayerLoadingTweaks.showPlaceholders },
                parentId = "experimental_placeholders"
            ),
            SettingSpec(
                id = "experimental_expand_threshold",
                itemKey = "item_experimental_expand_threshold",
                titleRes = R.string.presentation_batch_f_exp_expand_threshold_title,
                subtitleRes = R.string.presentation_batch_f_exp_expand_threshold_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("player loading", "threshold", "expand", "placeholder"),
                isAvailable = { it.fullPlayerLoadingTweaks.usesThresholds },
                parentId = "experimental_trigger_mode"
            ),
            SettingSpec(
                id = "experimental_apply_on_close",
                itemKey = "item_experimental_apply_on_close",
                titleRes = R.string.presentation_batch_f_exp_apply_on_close_title,
                subtitleRes = R.string.presentation_batch_f_exp_apply_on_close_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("player loading", "close", "collapse", "placeholder"),
                isAvailable = { it.fullPlayerLoadingTweaks.usesThresholds },
                parentId = "experimental_trigger_mode",
                getValue = { it.fullPlayerLoadingTweaks.applyPlaceholdersOnClose },
                onToggle = { viewModel, checked -> viewModel.setFullPlayerPlaceholdersOnClose(checked) }
            ),
            SettingSpec(
                id = "experimental_close_threshold",
                itemKey = "item_experimental_close_threshold",
                titleRes = R.string.presentation_batch_f_exp_close_threshold_title,
                subtitleRes = R.string.presentation_batch_f_exp_close_threshold_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("player loading", "threshold", "close", "collapse", "placeholder"),
                isAvailable = {
                    it.fullPlayerLoadingTweaks.usesThresholds && it.fullPlayerLoadingTweaks.applyPlaceholdersOnClose
                },
                parentId = "experimental_apply_on_close"
            ),
            SettingSpec(
                id = "experimental_transparent_placeholders",
                itemKey = "item_experimental_transparent_placeholders",
                titleRes = R.string.presentation_batch_f_exp_transparent_placeholders_title,
                subtitleRes = R.string.presentation_batch_f_exp_transparent_placeholders_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.SWITCH,
                keywordsStatic = listOf("player loading", "placeholder", "transparent", "invisible"),
                isAvailable = { it.fullPlayerLoadingTweaks.showPlaceholders },
                parentId = "experimental_placeholders",
                getValue = { it.fullPlayerLoadingTweaks.transparentPlaceholders },
                onToggle = { viewModel, checked -> viewModel.setTransparentPlaceholders(checked) }
            ),
            SettingSpec(
                id = "experimental_album_art_resolution",
                itemKey = "item_experimental_album_art_resolution",
                titleRes = R.string.presentation_batch_f_exp_album_art_resolution,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.Experimental.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf(
                    "album art", "artwork", "cover", "resolution", "quality", "image size", "visual quality"
                )
            ),
            SettingSpec(
                id = "developer_daily_mix",
                itemKey = "item_developer_daily_mix",
                titleRes = R.string.setcat_force_daily_mix_title,
                subtitleRes = R.string.setcat_force_daily_mix_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.SettingsCategory.createRoute("developer"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("daily mix", "regenerate", "playlist")
            ),
            SettingSpec(
                id = "developer_stats_regen",
                itemKey = "item_developer_stats_regen",
                titleRes = R.string.setcat_force_stats_title,
                subtitleRes = R.string.setcat_force_stats_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.SettingsCategory.createRoute("developer"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("statistics", "stats", "recalculate", "listening")
            ),
            SettingSpec(
                id = "developer_palette_regen",
                itemKey = "item_developer_palette_regen",
                titleRes = R.string.setcat_force_palette_title,
                subtitleRes = R.string.setcat_force_palette_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.SettingsCategory.createRoute("developer"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("palette", "regenerate", "colors", "album art")
            ),
            SettingSpec(
                id = "developer_test_setup",
                itemKey = "item_developer_test_setup",
                titleRes = R.string.setcat_test_setup_title,
                subtitleRes = R.string.setcat_test_setup_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.SettingsCategory.createRoute("developer"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("onboarding", "setup", "first run", "welcome")
            ),
            SettingSpec(
                id = "developer_test_crash",
                itemKey = "item_developer_test_crash",
                titleRes = R.string.setcat_trigger_crash_title,
                subtitleRes = R.string.setcat_trigger_crash_subtitle,
                category = SettingsCategory.DEVELOPER,
                subscreenRoute = Screen.SettingsCategory.createRoute("developer"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("crash", "test", "diagnostics", "debug")
            ),

            // --- EQUALIZER & DEVICE ---
            SettingSpec(
                id = "equalizer_main",
                itemKey = "item_equalizer_main",
                titleRes = R.string.settings_category_equalizer_title,
                subtitleRes = R.string.settings_category_equalizer_subtitle,
                category = SettingsCategory.EQUALIZER,
                subscreenRoute = Screen.Equalizer.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("equalizer", "eq", "bass", "treble", "bands", "frequencies")
            ),
            SettingSpec(
                id = "advanced_audio_headphone_correction",
                itemKey = AdvancedAudioSettingKeys.HEADPHONE_CORRECTION,
                titleRes = R.string.headphone_correction_title,
                subtitleRes = R.string.headphone_correction_subtitle,
                category = SettingsCategory.EQUALIZER,
                subscreenRoute = Screen.HeadphoneCorrection.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("autoeq", "headphones", "earphones", "iem", "correction", "harman", "profile")
            ),
            SettingSpec(
                id = "advanced_audio_parametric_eq",
                itemKey = AdvancedAudioSettingKeys.PARAMETRIC_EQ,
                titleRes = R.string.parametric_eq_title,
                subtitleRes = R.string.parametric_eq_subtitle,
                category = SettingsCategory.EQUALIZER,
                subscreenRoute = Screen.AdvancedAudio.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("parametric", "peq", "filter", "shelf", "preamp")
            ),
            SettingSpec(
                id = "advanced_audio_virtualizer",
                itemKey = AdvancedAudioSettingKeys.VIRTUALIZER,
                titleRes = R.string.presentation_batch_d_eq_virtualizer,
                subtitleRes = R.string.eq_sound_effects,
                category = SettingsCategory.EQUALIZER,
                subscreenRoute = Screen.AdvancedAudio.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("virtualizer", "surround", "spatial", "stereo widening", "3d", "effects")
            ),
            SettingSpec(
                id = "advanced_audio_loudness",
                itemKey = AdvancedAudioSettingKeys.LOUDNESS,
                titleRes = R.string.presentation_batch_d_eq_loudness,
                subtitleRes = R.string.eq_sound_effects,
                category = SettingsCategory.EQUALIZER,
                subscreenRoute = Screen.AdvancedAudio.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("loudness", "enhancer", "louder", "gain", "boost", "volume", "effects")
            ),
            SettingSpec(
                id = "advanced_audio_crossfeed",
                itemKey = AdvancedAudioSettingKeys.CROSSFEED,
                titleRes = R.string.crossfeed_title,
                subtitleRes = R.string.crossfeed_subtitle,
                category = SettingsCategory.EQUALIZER,
                subscreenRoute = Screen.AdvancedAudio.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("crossfeed", "bs2b", "headphones", "stereo", "binaural", "fatigue")
            ),
            SettingSpec(
                id = "advanced_audio_night_mode",
                itemKey = AdvancedAudioSettingKeys.NIGHT_MODE,
                titleRes = R.string.night_mode_title,
                subtitleRes = R.string.night_mode_subtitle,
                category = SettingsCategory.EQUALIZER,
                subscreenRoute = Screen.AdvancedAudio.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("night", "compressor", "dynamic range", "drc", "quiet", "volume", "limiter")
            ),
            SettingSpec(
                id = "device_capabilities",
                itemKey = "item_device_capabilities",
                titleRes = R.string.settings_category_device_capabilities_title,
                subtitleRes = R.string.settings_category_device_capabilities_subtitle,
                category = SettingsCategory.DEVICE_CAPABILITIES,
                subscreenRoute = Screen.DeviceCapabilities.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("device", "audio output", "capabilities", "formats", "hardware")
            ),
            SettingSpec(
                id = "device_capabilities_performance_diagnostics",
                itemKey = "item_device_capabilities_performance_diagnostics",
                titleRes = R.string.device_capabilities_advanced_diagnostics_title,
                subtitleRes = R.string.device_capabilities_advanced_diagnostics_description,
                category = SettingsCategory.DEVICE_CAPABILITIES,
                subscreenRoute = Screen.DeviceCapabilities.createRoute(),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("performance", "diagnostics", "lag", "stall", "report", "beta", "debug")
            ),

            // --- ABOUT ---
            SettingSpec(
                id = "about_app",
                itemKey = "item_about_app",
                titleRes = R.string.setcat_about_pixelplayer_title,
                subtitleRes = R.string.setcat_about_pixelplayer_subtitle,
                category = SettingsCategory.ABOUT,
                subscreenRoute = Screen.SettingsCategory.createRoute("about"),
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("version", "credits", "about", "info", "app")
            ),
            SettingSpec(
                id = "updates",
                itemKey = "item_updates",
                titleRes = R.string.updates_title,
                subtitleRes = R.string.updates_settings_subtitle,
                category = SettingsCategory.ABOUT,
                subscreenRoute = Screen.Updates.route,
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("update", "upgrade", "version", "alpha", "stable", "github", "channel")
            ),
            SettingSpec(
                id = "about_licenses",
                itemKey = "item_about_licenses",
                titleRes = R.string.about_licenses_title,
                subtitleRes = R.string.about_licenses_subtitle,
                category = SettingsCategory.ABOUT,
                subscreenRoute = Screen.Licenses.route,
                type = SettingType.NAVIGABLE_CARD,
                keywordsStatic = listOf("licenses", "open source", "third party", "notices", "attribution", "fonts")
            )
        )
    }
}
