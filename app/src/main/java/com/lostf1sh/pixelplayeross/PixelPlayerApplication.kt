package com.lostf1sh.pixelplayeross

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.lostf1sh.pixelplayeross.data.diagnostics.AdvancedPerformanceDiagnosticsController
import com.lostf1sh.pixelplayeross.data.media.SongMetadataEditor
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.playlist.M3uSyncCoordinator
import com.lostf1sh.pixelplayeross.data.repository.ArtistImageRepository
import com.lostf1sh.pixelplayeross.presentation.viewmodel.LibraryStateHolder
import com.lostf1sh.pixelplayeross.presentation.viewmodel.ThemeStateHolder
import com.lostf1sh.pixelplayeross.utils.AlbumArtCacheManager
import com.lostf1sh.pixelplayeross.utils.FolderArtworkSettingsCoordinator
import com.lostf1sh.pixelplayeross.utils.AppLocaleManager
import com.lostf1sh.pixelplayeross.utils.CrashHandler
import com.lostf1sh.pixelplayeross.utils.MediaMetadataRetrieverPool
import com.lostf1sh.pixelplayeross.utils.OnDemandIpadicTokenizer
import com.lostf1sh.pixelplayeross.utils.PhoneOrientationPolicy
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

@HiltAndroidApp
class PixelPlayerApplication : Application(), ImageLoaderFactory, Configuration.Provider {

    @Inject
    lateinit var workerFactory: dagger.Lazy<HiltWorkerFactory>

    @Inject
    lateinit var imageLoader: dagger.Lazy<ImageLoader>

    @Inject
    lateinit var themeStateHolder: dagger.Lazy<ThemeStateHolder>

    @Inject
    lateinit var artistImageRepository: dagger.Lazy<ArtistImageRepository>

    @Inject
    lateinit var libraryStateHolder: dagger.Lazy<LibraryStateHolder>

    @Inject
    lateinit var userPreferencesRepository: dagger.Lazy<UserPreferencesRepository>

    @Inject
    lateinit var folderArtworkSettingsCoordinator: dagger.Lazy<FolderArtworkSettingsCoordinator>

    @Inject
    lateinit var syncManager: dagger.Lazy<com.lostf1sh.pixelplayeross.data.worker.SyncManager>

    @Inject
    lateinit var advancedPerformanceDiagnosticsController: dagger.Lazy<AdvancedPerformanceDiagnosticsController>

    @Inject
    lateinit var m3uSyncCoordinator: dagger.Lazy<M3uSyncCoordinator>

    @Inject
    lateinit var updateCheckScheduler: dagger.Lazy<com.lostf1sh.pixelplayeross.data.update.UpdateCheckScheduler>

    @Inject
    lateinit var songMetadataEditor: dagger.Lazy<SongMetadataEditor>

    @Inject
    lateinit var loudnessScanScheduler: dagger.Lazy<com.lostf1sh.pixelplayeross.data.loudness.LoudnessScanScheduler>

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var imageLoaderCreated = false

    @Volatile
    private var deferredCoordinatorsStarted = false

    @Volatile
    private var processStartedBeforeDeferredInit = false

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "pixelplayer_music_channel"
    }

    private val appLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            if (deferredCoordinatorsStarted) {
                libraryStateHolder.get().restoreAfterTrimIfNeeded()
                m3uSyncCoordinator.get().onAppForeground()
                advancedPerformanceDiagnosticsController.get().onAppForeground()
                // Gives songs cut off by an interrupted tag save (a failed write-back, or the app
                // being killed mid-write) their edited audio back, and lists the ones the app can no
                // longer write to so the player can ask the user for access.
                startupScope.launch { songMetadataEditor.get().resumeInterruptedWriteBacks() }
            } else {
                processStartedBeforeDeferredInit = true
            }
        }

        override fun onResume(owner: LifecycleOwner) {
            if (deferredCoordinatorsStarted) {
                // Image access can change while system settings is open, without restarting us.
                startupScope.launch { folderArtworkSettingsCoordinator.get().reconcile() }
            }
        }

        override fun onStop(owner: LifecycleOwner) {
            processStartedBeforeDeferredInit = false
            if (deferredCoordinatorsStarted) {
                advancedPerformanceDiagnosticsController.get().onAppBackground()
            }
        }
    }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocaleManager.wrapContext(base))
    }

    override fun onCreate() {
        super.onCreate()
        OnDemandIpadicTokenizer.initialize(this)

        if (BuildConfig.BUILD_TYPE != "benchmark") {
            CrashHandler.install(this)
        }

        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        } else {
            Timber.plant(ReleaseTree())
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "PixelPlayer Music Playback",
                NotificationManager.IMPORTANCE_LOW
            )
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(appLifecycleObserver)

        registerActivityLifecycleCallbacks(PhoneOrientationPolicy)

        // Defer non-critical background coordinators until the main thread is idle after first
        // frame draw so cold launch reaches MainActivity rendering without constructing their
        // Hilt graphs on the critical path.
        val startDeferredCoordinators = {
            if (!deferredCoordinatorsStarted) {
                deferredCoordinatorsStarted = true
                syncManager.get().start()
                m3uSyncCoordinator.get().start()
                updateCheckScheduler.get().start()
                loudnessScanScheduler.get().start()
                advancedPerformanceDiagnosticsController.get().start(startupScope)
                if (processStartedBeforeDeferredInit) {
                    libraryStateHolder.get().restoreAfterTrimIfNeeded()
                    m3uSyncCoordinator.get().onAppForeground()
                    advancedPerformanceDiagnosticsController.get().onAppForeground()
                    startupScope.launch {
                        songMetadataEditor.get().resumeInterruptedWriteBacks()
                        folderArtworkSettingsCoordinator.get().reconcile()
                    }
                }
            }
        }
        Looper.myQueue().addIdleHandler {
            startDeferredCoordinators()
            false
        }
        // Fallback in case the main thread stays continuously busy (e.g. heavy animation loop).
        Handler(Looper.getMainLooper()).postDelayed(startDeferredCoordinators, 1_500L)

        startupScope.launch {
            val savedLimit = runCatching {
                userPreferencesRepository.get().albumArtCacheLimitMbFlow.first()
            }.getOrNull()
            if (savedLimit != null) {
                AlbumArtCacheManager.configuredCacheLimitMb = savedLimit.toLong()
            }
        }

        // Collected rather than read once: the preference can also change underneath us, most
        // notably when a backup restore writes it straight into DataStore. A stale mirror would
        // leave the toggle reporting one thing while artwork resolution did another.
        startupScope.launch {
            userPreferencesRepository.get().useFolderAlbumArtFlow.collect {
                folderArtworkSettingsCoordinator.get().reconcile()
            }
        }
    }

    override fun newImageLoader(): ImageLoader {
        imageLoaderCreated = true
        return imageLoader.get()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)

        if (imageLoaderCreated) {
            imageLoader.get().memoryCache?.trimMemory(level)
        }

        val isRunningModerateOrHigher =
            level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE until ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        val isRunningLowOrCritical =
            level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW until ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        val isRunningCritical =
            level in ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL until ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        val isBackgroundPressure = level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND

        if (deferredCoordinatorsStarted) {
            if (isRunningModerateOrHigher || isBackgroundPressure) {
                themeStateHolder.get().trimMemory(level)
            }

            if (isRunningLowOrCritical || isBackgroundPressure) {
                artistImageRepository.get().trimMemory()
                MediaMetadataRetrieverPool.clear()
                com.lostf1sh.pixelplayeross.ui.glancewidget.AlbumArtBitmapCache.clear()
            }

            libraryStateHolder.get().trimMemory(level)
        } else if (isRunningLowOrCritical || isBackgroundPressure) {
            MediaMetadataRetrieverPool.clear()
            com.lostf1sh.pixelplayeross.ui.glancewidget.AlbumArtBitmapCache.clear()
        }

        if (imageLoaderCreated && (isRunningCritical || level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE)) {
            imageLoader.get().memoryCache?.clear()
        }
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory.get())
            .build()

}
