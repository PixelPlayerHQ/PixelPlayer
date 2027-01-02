package com.pixel.player.presentation.youtube

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import com.pixel.player.di.AppScope
import com.pixel.player.di.DispatcherProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * What the sign-in page leaves in the files of the WebView. Its cookies open the Google account and
 * are not encrypted there, so they go as soon as the page closes. In case the app is killed before
 * that, a marker tells the next start to do it.
 */
@Singleton
class YouTubeSignInTraces @Inject constructor(
    @ApplicationContext private val context: Context,
    @AppScope private val scope: CoroutineScope,
    private val dispatchers: DispatcherProvider,
) {
    private val marker get() = markerIn(context)
    private val mutex = Mutex()

    /** More than one for a moment when the activity is recreated. */
    private val openPages = AtomicInteger()

    /** Its files must not be deleted under a WebView that this process has started. */
    @Volatile
    private var isWebViewStarted = false

    fun onPageOpened() {
        openPages.incrementAndGet()
    }

    /** Call it once the WebView is destroyed. */
    fun onPageClosed() {
        openPages.decrementAndGet()
        scope.launch { clear() }
    }

    fun onWebViewStarted() {
        isWebViewStarted = true
    }

    /** Has to be true before the WebView of an open page is created. */
    suspend fun leaveMarker(): Boolean = mutex.withLock {
        withContext(dispatchers.io) {
            try {
                if (marker.exists() && !isWebViewStarted) deleteFiles()
                marker.createNewFile()
                true
            } catch (e: IOException) {
                Timber.w(e, "Could not prepare the sign-in page")
                false
            }
        }
    }

    /** Does nothing without a marker, and leaves an open page alone: that one clears up itself. */
    suspend fun clear() = mutex.withLock {
        withContext(dispatchers.io) {
            if (openPages.get() > 0 || !marker.exists()) return@withContext
            val isClear = if (isWebViewStarted) {
                clearWebView()
                true
            } else {
                deleteFiles()
            }
            if (isClear) marker.delete()
        }
    }

    /** Returns once the cookies are gone. Only with a WebView that has started. */
    suspend fun clearWebView() {
        withContext(dispatchers.main) {
            WebStorage.getInstance().deleteAllData()
            suspendCancellableCoroutine<Unit> { continuation ->
                CookieManager.getInstance().removeAllCookies { continuation.resume(Unit) }
            }
        }
        withContext(dispatchers.io) { CookieManager.getInstance().flush() }
    }

    /** Needs no WebView, which would take long to start. The app shows no other web pages. */
    private fun deleteFiles(): Boolean = listOf(
        File(context.dataDir, "app_webview"),
        File(context.cacheDir, "WebView"),
        File(context.cacheDir, "org.chromium.android_webview"),
    ).all { it.deleteRecursively() }

    companion object {
        /** Whether a sign-in page was open when the app ended. Reads the disk. */
        fun areLeft(context: Context): Boolean = markerIn(context).exists()

        private fun markerIn(context: Context) = File(context.noBackupFilesDir, "youtube_sign_in_page")
    }
}
