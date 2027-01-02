package com.pixel.player

import android.app.ActivityManager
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
import com.pixel.player.R
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.backup.restore.PendingRestores
import com.pixel.player.data.backup.restore.RestoreExecutor
import com.pixel.player.data.backup.restore.RestoreJournal
import com.pixel.player.data.backup.restore.TransferredLibrary
import com.pixel.player.data.diagnostics.AdvancedPerformanceDiagnosticsController
import com.pixel.player.data.media.SongMetadataEditor
import com.pixel.player.data.preferences.ThemePreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.playlist.M3uSyncCoordinator
import com.pixel.player.data.repository.ArtistImageRepository
import com.pixel.player.data.service.BluetoothAutoPlayReceiver
import com.pixel.player.presentation.viewmodel.LibraryStateHolder
import com.pixel.player.presentation.viewmodel.ThemeStateHolder
import com.pixel.player.utils.AlbumArtCacheManager
import com.pixel.player.utils.FolderArtworkSettingsCoordinator
import com.pixel.player.utils.AppLocaleManager
import com.pixel.player.utils.CrashHandler
import com.pixel.player.utils.MediaMetadataRetrieverPool
import com.pixel.player.utils.OnDemandIpadicTokenizer
import com.pixel.player.utils.PhoneOrientationPolicy
import com.pixel.player.utils.StaleCacheFiles
import com.pixel.player.utils.shareAppThemeWithSystem
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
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
    lateinit var nlpPlaylistGenerator: dagger.Lazy<com.pixel.player.data.playlist.NlpPlaylistGenerator>

    @Inject
    lateinit var userPreferencesRepository: dagger.Lazy<UserPreferencesRepository>

    @Inject
    lateinit var themePreferencesRepository: dagger.Lazy<ThemePreferencesRepository>

    @Inject
    lateinit var folderArtworkSettingsCoordinator: dagger.Lazy<FolderArtworkSettingsCoordinator>

    @Inject
    lateinit var syncManager: dagger.Lazy<com.pixel.player.data.worker.SyncManager>

    @Inject
    lateinit var advancedPerformanceDiagnosticsController: dagger.Lazy<AdvancedPerformanceDiagnosticsController>

    @Inject
    lateinit var m3uSyncCoordinator: dagger.Lazy<M3uSyncCoordinator>

    @Inject
    lateinit var updateCheckScheduler: dagger.Lazy<com.pixel.player.data.update.UpdateCheckScheduler>

    @Inject
    lateinit var songMetadataEditor: dagger.Lazy<SongMetadataEditor>

    @Inject
    lateinit var loudnessScanScheduler: dagger.Lazy<com.pixel.player.data.loudness.LoudnessScanScheduler>

    @Inject
    lateinit var restoreExecutor: dagger.Lazy<RestoreExecutor>

    @Inject
    lateinit var pendingRestores: dagger.Lazy<PendingRestores>

    @Inject
    lateinit var transferredLibrary: dagger.Lazy<TransferredLibrary>

    @Inject
    lateinit var youTubeSignInTraces: dagger.Lazy<com.pixel.player.presentation.youtube.YouTubeSignInTraces>

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var imageLoaderCreated = false

    @Volatile
    private var deferredCoordinatorsStarted = false

    @Volatile
    private var processStartedBeforeDeferredInit = false

    /** False in a process that only ran a widget, a worker or a broadcast; it has no UI caches to trim. */
    @Volatile
    private var hasBeenInForeground = false

    private val mainHandler = Handler(Looper.getMainLooper())

    companion object {
        const val NOTIFICATION_CHANNEL_ID = "pixelplayer_music_channel"

        /** Long enough that switching apps for a moment keeps the decoded covers. */
        private const val BACKGROUND_ARTWORK_TRIM_DELAY_MS = 45_000L
    }

    /**
     * Android does not report a hidden UI while the playback service runs in the foreground, so
     * decoded covers would stay in memory for as long as music plays.
     */
    @Suppress("DEPRECATION")
    private val trimArtworkInBackground = Runnable {
        if (!imageLoaderCreated) return@Runnable
        val memoryCache = imageLoader.get().memoryCache ?: return@Runnable
        if (getSystemService(ActivityManager::class.java)?.isLowRamDevice == true) {
            memoryCache.clear()
        } else {
            memoryCache.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        }
    }

    private val appLifecycleObserver = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            hasBeenInForeground = true
            mainHandler.removeCallbacks(trimArtworkInBackground)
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
            mainHandler.postDelayed(trimArtworkInBackground, BACKGROUND_ARTWORK_TRIM_DELAY_MS)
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

        CrashHandler.install(this)

        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        } else {
            Timber.plant(ReleaseTree())
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.notification_channel_playback),
                NotificationManager.IMPORTANCE_LOW
            )
            val notificationManager = getSystemService(NotificationManager::class.java)
            notificationManager.createNotificationChannel(channel)
        }

        ProcessLifecycleOwner.get().lifecycle.addObserver(appLifecycleObserver)

        registerActivityLifecycleCallbacks(PhoneOrientationPolicy)

        // MainActivity starts these after its first frame, see onFirstFrame. This covers processes
        // without an activity and a main thread that never goes idle.
        mainHandler.postDelayed(::startDeferredCoordinators, 1_500L)

        startupScope.launch { AppLocaleManager.moveStoredLanguageToSystem(this@PixelPlayerApplication) }
        startupScope.launch {
            if (RestoreJournal.isInterrupted(this@PixelPlayerApplication)) {
                restoreExecutor.get().undoInterrupted()
            }
            if (TransferredLibrary.isUnchecked(this@PixelPlayerApplication)) {
                transferredLibrary.get().takeOver()
            }
        }

        // These are collected rather than read once: the preferences can also change underneath us,
        // most notably when a backup restore writes them straight into DataStore. A stale mirror
        // would leave the settings reporting one thing while artwork resolution did another.
        startupScope.launch {
            userPreferencesRepository.get().albumArtCacheLimitMbFlow.collect { limitMb ->
                AlbumArtCacheManager.configuredCacheLimitMb = limitMb.toLong()
            }
        }
        startupScope.launch {
            userPreferencesRepository.get().useFolderAlbumArtFlow.collect {
                folderArtworkSettingsCoordinator.get().reconcile()
            }
        }
    }

    /**
     * Called once MainActivity has drawn its first frame. The non-critical background coordinators
     * start once the main thread is idle after it, so that building their Hilt graphs does not
     * delay a cold launch.
     */
    fun onFirstFrame() {
        Looper.myQueue().addIdleHandler {
            startDeferredCoordinators()
            false
        }
    }

    private fun startDeferredCoordinators() {
        if (deferredCoordinatorsStarted) return
        deferredCoordinatorsStarted = true
        syncManager.get().start()
        m3uSyncCoordinator.get().start()
        updateCheckScheduler.get().start()
        loudnessScanScheduler.get().start()
        startupScope.launch {
            if (PendingRestoreStore.hasPending(this@PixelPlayerApplication)) pendingRestores.get().start()
        }
        startupScope.launch { StaleCacheFiles.delete(cacheDir) }
        startupScope.launch {
            if (com.pixel.player.presentation.youtube.YouTubeSignInTraces.areLeft(this@PixelPlayerApplication)) {
                youTubeSignInTraces.get().clear()
            }
        }
        startupScope.launch {
            BluetoothAutoPlayReceiver.followSetting(
                this@PixelPlayerApplication,
                userPreferencesRepository.get().bluetoothAutoPlayFlow
            )
        }
        advancedPerformanceDiagnosticsController.get().start(startupScope)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            startupScope.launch {
                shareAppThemeWithSystem(this@PixelPlayerApplication, themePreferencesRepository.get())
            }
        }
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
            if (hasBeenInForeground && (isRunningModerateOrHigher || isBackgroundPressure)) {
                themeStateHolder.get().trimMemory(level)
            }

            if (isRunningLowOrCritical || isBackgroundPressure) {
                artistImageRepository.get().trimMemory()
                nlpPlaylistGenerator.get().trimMemory()
                MediaMetadataRetrieverPool.clear()
                com.pixel.player.ui.glancewidget.AlbumArtBitmapCache.clear()
            }

            if (hasBeenInForeground) libraryStateHolder.get().trimMemory(level)
        } else if (isRunningLowOrCritical || isBackgroundPressure) {
            MediaMetadataRetrieverPool.clear()
            com.pixel.player.ui.glancewidget.AlbumArtBitmapCache.clear()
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
