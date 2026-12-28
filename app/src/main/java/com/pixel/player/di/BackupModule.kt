package com.pixel.player.di

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.pixel.player.data.backup.format.BackupFormatDetector
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.module.ArtistImagesModuleHandler
import com.pixel.player.data.backup.module.AudioBookmarksModuleHandler
import com.pixel.player.data.backup.module.BackupModuleHandler
import com.pixel.player.data.backup.module.EngagementStatsModuleHandler
import com.pixel.player.data.backup.module.EqualizerModuleHandler
import com.pixel.player.data.backup.module.FavoritesModuleHandler
import com.pixel.player.data.backup.module.GlobalSettingsModuleHandler
import com.pixel.player.data.backup.module.HiddenSongsModuleHandler
import com.pixel.player.data.backup.module.LyricsModuleHandler
import com.pixel.player.data.backup.module.PlaybackHistoryModuleHandler
import com.pixel.player.data.backup.module.PlaylistsModuleHandler
import com.pixel.player.data.backup.module.QuickFillModuleHandler
import com.pixel.player.data.backup.module.SearchHistoryModuleHandler
import com.pixel.player.data.backup.module.TransitionsModuleHandler
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object BackupModule {

    @Provides
    @Singleton
    @BackupGson
    fun provideBackupGson(): Gson {
        // Compact and without HTML escaping, which would turn every "<" of a synced lyric into six
        // characters: large sections have a size limit.
        return GsonBuilder()
            .disableHtmlEscaping()
            .serializeNulls()
            .create()
    }

    @Provides
    @Singleton
    fun provideBackupFormatDetector(): BackupFormatDetector {
        return BackupFormatDetector()
    }

    @Provides
    @Singleton
    fun provideModuleHandlers(
        playlistsHandler: PlaylistsModuleHandler,
        globalSettingsHandler: GlobalSettingsModuleHandler,
        favoritesHandler: FavoritesModuleHandler,
        lyricsHandler: LyricsModuleHandler,
        searchHistoryHandler: SearchHistoryModuleHandler,
        transitionsHandler: TransitionsModuleHandler,
        engagementStatsHandler: EngagementStatsModuleHandler,
        playbackHistoryHandler: PlaybackHistoryModuleHandler,
        quickFillHandler: QuickFillModuleHandler,
        artistImagesHandler: ArtistImagesModuleHandler,
        equalizerHandler: EqualizerModuleHandler,
        audioBookmarksHandler: AudioBookmarksModuleHandler,
        hiddenSongsHandler: HiddenSongsModuleHandler
    ): Map<BackupSection, BackupModuleHandler> {
        return mapOf(
            BackupSection.PLAYLISTS to playlistsHandler,
            BackupSection.GLOBAL_SETTINGS to globalSettingsHandler,
            BackupSection.FAVORITES to favoritesHandler,
            BackupSection.LYRICS to lyricsHandler,
            BackupSection.SEARCH_HISTORY to searchHistoryHandler,
            BackupSection.TRANSITIONS to transitionsHandler,
            BackupSection.ENGAGEMENT_STATS to engagementStatsHandler,
            BackupSection.PLAYBACK_HISTORY to playbackHistoryHandler,
            BackupSection.QUICK_FILL to quickFillHandler,
            BackupSection.ARTIST_IMAGES to artistImagesHandler,
            BackupSection.EQUALIZER to equalizerHandler,
            BackupSection.AUDIO_BOOKMARKS to audioBookmarksHandler,
            BackupSection.HIDDEN_SONGS to hiddenSongsHandler
        )
    }
}
