package com.pixel.player.di

import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.innertube.InnerTubeCatalog
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class YouTubeModule {
    @Binds
    abstract fun bindYouTubeMusicCatalog(impl: InnerTubeCatalog): YouTubeMusicCatalog
}
