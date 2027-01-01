package com.pixel.player.presentation.navigation

import androidx.compose.runtime.Immutable
import com.pixel.player.data.stats.RecapPeriod
import com.pixel.player.data.stats.StatsTimeRange
import java.net.URLEncoder

/**
 * Encodes a free-text route argument. Only `createRoute` does this and Navigation decodes it again,
 * so callers pass the plain value and screens read it as it is.
 */
private fun encodeRouteArgument(value: String): String =
    URLEncoder.encode(value, "UTF-8").replace("+", "%20")

@Immutable
sealed class Screen(val route: String) {
    object Home : Screen("home")
    object Search : Screen("search")
    object Library : Screen("library")
    object Settings : Screen("settings")
    object Accounts : Screen("settings_accounts?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "settings_accounts?highlightKey=$highlightKey" else "settings_accounts"
    }
    object SettingsCategory : Screen("settings_category/{categoryId}?highlightKey={highlightKey}") {
        fun createRoute(categoryId: String, highlightKey: String? = null) =
            if (highlightKey != null) "settings_category/$categoryId?highlightKey=$highlightKey" else "settings_category/$categoryId"
    }
    object PaletteStyle : Screen("palette_style_settings?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "palette_style_settings?highlightKey=$highlightKey" else "palette_style_settings"
    }
    object CollageSettings : Screen("collage_settings?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "collage_settings?highlightKey=$highlightKey" else "collage_settings"
    }
    object Experimental : Screen("experimental_settings?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "experimental_settings?highlightKey=$highlightKey" else "experimental_settings"
    }
    object LyricsSettings : Screen("lyrics_settings?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "lyrics_settings?highlightKey=$highlightKey" else "lyrics_settings"
    }
    object ShuffleModeSettings : Screen("settings_shuffle_mode")
    object PlaylistImport : Screen("playlist_import")
    object NavBarStyleSettings : Screen("nav_bar_style_settings?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "nav_bar_style_settings?highlightKey=$highlightKey" else "nav_bar_style_settings"
    }
    object NowPlayingSettings : Screen("now_playing_settings?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "now_playing_settings?highlightKey=$highlightKey" else "now_playing_settings"
    }
    object ThemePresetSettings : Screen("theme_preset_settings")
    object TitleFontsSettings : Screen("title_fonts_settings")
    object HomeSectionsSettings : Screen("home_sections_settings")
    object PlayerLayoutSettings : Screen("player_layout_settings")
    object VisualizerSettings : Screen("visualizer_settings")
    object Visualizer : Screen("visualizer")
    object BlurSettings : Screen("blur_settings?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "blur_settings?highlightKey=$highlightKey" else "blur_settings"
    }
    object PlaylistDetail : Screen("playlist_detail/{playlistId}") {
        fun createRoute(playlistId: String) = "playlist_detail/${encodeRouteArgument(playlistId)}"
    }

    object  DailyMixScreen : Screen("daily_mix")
    object RecentlyPlayed : Screen("recently_played")
    object Radio : Screen("radio")
    object Stats : Screen("stats?range={range}") {
        /** Opens on [range], or on the default range. */
        fun createRoute(range: StatsTimeRange? = null) = if (range != null) "stats?range=${range.name}" else "stats"
    }
    object Recap : Screen("recap/{period}") {
        fun createRoute(period: RecapPeriod) = "recap/${period.id}"
    }
    object RecapHub : Screen("recap_hub")
    object Duplicates : Screen("duplicates?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "duplicates?highlightKey=$highlightKey" else "duplicates"
    }
    object GenreDetail : Screen("genre_detail/{genreId}") {
        fun createRoute(genreId: String) = "genre_detail/${encodeRouteArgument(genreId)}"
    }
    object DJSpace : Screen("dj_space")
    object AlbumDetail : Screen("album_detail/{albumId}") {
        fun createRoute(albumId: Long) = "album_detail/$albumId"
    }

    object ArtistDetail : Screen("artist_detail/{artistId}") {
        fun createRoute(artistId: Long) = "artist_detail/$artistId"
    }

    object EditTransition : Screen("edit_transition?playlistId={playlistId}") {
        fun createRoute(playlistId: String?) =
            if (playlistId != null) "edit_transition?playlistId=${encodeRouteArgument(playlistId)}" else "edit_transition"
    }

    object About : Screen("about")
    object Licenses : Screen("licenses")
    object EasterEgg : Screen("easter_egg")

    object ArtistSettings : Screen("artist_settings?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "artist_settings?highlightKey=$highlightKey" else "artist_settings"
    }
    object DelimiterConfig : Screen("delimiter_config")
    object WordDelimiterConfig : Screen("word_delimiter_config")
    object ExcludedDirectories : Screen("excluded_directories")
    object HiddenSongs : Screen("hidden_songs")
    object Equalizer : Screen("equalizer?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "equalizer?highlightKey=$highlightKey" else "equalizer"
    }
    object AdvancedAudio : Screen("advanced_audio?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "advanced_audio?highlightKey=$highlightKey" else "advanced_audio"
    }
    object HeadphoneCorrection : Screen("headphone_correction?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "headphone_correction?highlightKey=$highlightKey" else "headphone_correction"
    }
    object DeviceCapabilities : Screen("device_capabilities?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "device_capabilities?highlightKey=$highlightKey" else "device_capabilities"
    }
    object NavidromeDashboard : Screen("navidrome_dashboard")
    object NavidromeStreamingSettings : Screen("navidrome_streaming_settings?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "navidrome_streaming_settings?highlightKey=$highlightKey" else "navidrome_streaming_settings"
    }
    object JellyfinDashboard : Screen("jellyfin_dashboard")
    object YouTubeMusicSettings : Screen("youtube_music_settings?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "youtube_music_settings?highlightKey=$highlightKey" else "youtube_music_settings"
    }

    /** Only opened while the beta is on. */
    object YouTubeSignIn : Screen("youtube_sign_in")

    /** An album or playlist of YouTube Music. */
    object YouTubeCollection : Screen("youtube_collection/{browseId}") {
        fun createRoute(browseId: String) = "youtube_collection/${encodeRouteArgument(browseId)}"
    }
    object YouTubeArtist : Screen("youtube_artist/{browseId}") {
        fun createRoute(browseId: String) = "youtube_artist/${encodeRouteArgument(browseId)}"
    }

    /** The library of the account that is signed in to YouTube Music. */
    object YouTubeAccountLibrary : Screen("youtube_account_library")

    /** A mood, a chart or everything behind a shelf's "Show all". */
    object YouTubeBrowse : Screen("youtube_browse/{browseId}?params={params}&title={title}") {
        fun createRoute(browseId: String, params: String?, title: String) =
            "youtube_browse/${encodeRouteArgument(browseId)}?params=${encodeRouteArgument(params.orEmpty())}" +
                "&title=${encodeRouteArgument(title)}"
    }
    object CloudDownloads : Screen("cloud_downloads?highlightKey={highlightKey}") {
        fun createRoute(highlightKey: String? = null) =
            if (highlightKey != null) "cloud_downloads?highlightKey=$highlightKey" else "cloud_downloads"
    }
    object Updates : Screen("updates")

    object AudioBookmarks : Screen("audio_bookmarks")
    object AudioBookmarkFolder : Screen("audio_bookmarks/{songId}") {
        fun createRoute(songId: String) = "audio_bookmarks/${encodeRouteArgument(songId)}"
    }

}
