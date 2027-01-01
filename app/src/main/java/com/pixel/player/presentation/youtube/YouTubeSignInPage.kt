package com.pixel.player.presentation.youtube

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ServiceWorkerController
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.YouTubeWebSession
import com.pixel.player.data.youtube.account.YouTubeLogin
import com.pixel.player.presentation.components.PlayerSheetAwareBackHandler
import com.pixel.player.presentation.components.miniPlayerClearance
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import java.io.ByteArrayInputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import timber.log.Timber

private const val SIGN_IN_URL =
    "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"
private const val MUSIC_HOST = "music.youtube.com"
private const val MUSIC_URL = "https://$MUSIC_HOST/"
private const val MUSIC_APP = "com.google.android.apps.youtube.music"

/** The sites of YouTube that take part in signing in. None of them can change anything in the account. */
private val SIGN_IN_HOSTS = setOf("accounts.youtube.com", "consent.youtube.com")

private const val SESSION_POLL_MS = 250L
private const val SESSION_TIMEOUT_MS = 10_000L

/**
 * Answers null until the page knows its visitor, and on any other site. The page keeps what it
 * knows in `ytcfg` while its own scripts are missing, see [maySendFromSignIn].
 */
private const val SESSION_SCRIPT = """(function() {
    if (window.location.origin !== 'https://music.youtube.com' || document.readyState === 'loading') return null;
    var config = (window.yt && window.yt.config_) || (window.ytcfg && window.ytcfg.data_);
    if (!config || !config.VISITOR_DATA) return null;
    function text(value) { return value == null ? null : String(value); }
    return [text(config.VISITOR_DATA), text(config.DATASYNC_ID), text(config.SESSION_INDEX)];
})()"""

/** What to do with an address the sign-in page leads to. */
internal enum class SignInNavigation {
    OPEN,

    /** YouTube Music wants its own app instead of this browser. It serves its page to a desktop. */
    OPEN_AS_DESKTOP,
    IGNORE,
}

/**
 * Accounts of a company or school sign in on a page of their own, so any host will do, but only over
 * https. Of YouTube only what signing in needs opens. Nothing leads out of the app.
 */
internal fun signInNavigationOf(address: String): SignInNavigation {
    val url = address.toHttpUrlOrNull()
    val isStore = if (url != null) {
        url.host == "play.google.com" && url.pathSegments.first() == "store"
    } else {
        address.startsWith("intent:", ignoreCase = true) || address.startsWith("market:", ignoreCase = true)
    }
    return when {
        isStore -> if (MUSIC_APP in address) SignInNavigation.OPEN_AS_DESKTOP else SignInNavigation.IGNORE
        url != null && url.isPlainHttps && maySendFromSignIn(address, isPage = true) -> SignInNavigation.OPEN
        else -> SignInNavigation.IGNORE
    }
}

/**
 * Whether the browser may ask for [address], [isPage] if it is not just a part of one. With the
 * account's cookies the scripts of YouTube Music could play and change things. So its page is
 * loaded for what it says about the account, but nothing that the page asks for.
 */
internal fun maySendFromSignIn(address: String, isPage: Boolean): Boolean {
    val host = address.toHttpUrlOrNull()?.host ?: return true
    val isYouTube = host == "youtube.com" || host.endsWith(".youtube.com")
    return !isYouTube || host in SIGN_IN_HOSTS || (isPage && host == MUSIC_HOST)
}

internal fun isYouTubeMusicPage(address: String): Boolean {
    val url = address.toHttpUrlOrNull() ?: return false
    return url.isPlainHttps && url.host == MUSIC_HOST
}

private val HttpUrl.isPlainHttps: Boolean
    get() = isHttps && port == 443 && username.isEmpty() && password.isEmpty()

/** [answer] is what [SESSION_SCRIPT] returned, as JSON. Null while the page is not ready. */
internal fun youTubeSessionOf(cookies: String, answer: String): YouTubeWebSession? {
    val values = Json.parseToJsonElement(answer) as? JsonArray ?: return null
    fun textAt(index: Int) =
        (values.getOrNull(index) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
    return YouTubeWebSession(
        cookies = cookies,
        visitorData = textAt(0) ?: return null,
        dataSyncId = textAt(1),
        sessionIndex = textAt(2)
    )
}

/** [userAgent] of this WebView, as the same browser on a desktop would send it. */
internal fun desktopUserAgent(userAgent: String): String = userAgent
    .replaceFirst(Regex("""\([^)]*\)"""), "(X11; Linux x86_64)")
    .replace(Regex("""Version/\S+ """), "")
    .replace(" Mobile ", " ")

/**
 * Google's sign-in page, until YouTube Music opens with an account. Once it is gone, so is
 * everything it stored: what is left of the sign-in is the session given to [viewModel].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun YouTubeSignInPage(
    viewModel: YouTubeSignInViewModel,
    playerViewModel: PlayerViewModel,
) {
    val traces = viewModel.traces
    val browser = remember(viewModel) { SignInBrowser(traces, viewModel::onPageFailed) }
    DisposableEffect(browser) {
        traces.onPageOpened()
        onDispose {
            browser.close()
            traces.onPageClosed()
        }
    }
    val isPrepared by produceState(initialValue = false, browser) {
        value = traces.leaveMarker()
        if (!value) viewModel.onPageFailed(YouTubeSignInFailure.UNFINISHED)
    }
    LaunchedEffect(browser, isPrepared) {
        if (isPrepared) browser.open()
    }
    // Also while the app is in the background, where nothing is composed.
    LaunchedEffect(browser) {
        viewModel.step.first { it != YouTubeSignInStep.Page }
        browser.stop()
    }
    val hasCurrentSong by playerViewModel.hasCurrentSongState.collectAsStateWithLifecycle()

    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    PlayerSheetAwareBackHandler(
        coordinator = playerViewModel.playerSheetBackCoordinator,
        enabled = true,
        onBack = { if (!browser.goBack()) viewModel.cancel() }
    )
    val isAtYouTubeMusic = browser.isAtYouTubeMusic
    LaunchedEffect(browser, isAtYouTubeMusic) {
        if (!isAtYouTubeMusic) return@LaunchedEffect
        val session = browser.awaitSession()
        browser.stop()
        if (session != null) viewModel.onSession(session) else viewModel.onPageFailed(YouTubeSignInFailure.UNFINISHED)
    }

    // The keyboard's target, so that the page is laid out once and not in every frame.
    val bottomInsets = WindowInsets.imeAnimationTarget.union(
        if (hasCurrentSong) WindowInsets(bottom = miniPlayerClearance()) else WindowInsets.navigationBars
    ).only(WindowInsetsSides.Bottom)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(bottomInsets.asPaddingValues())
    ) {
        AddressBar(browser, onClose = viewModel::cancel)
        Box(Modifier.weight(1f)) {
            if (isPrepared) {
                AndroidView(
                    factory = browser::createView,
                    modifier = Modifier.fillMaxSize(),
                    // Not just covered: an invisible page takes no touch and no key, and is not read out.
                    update = { it.visibility = if (browser.isHidden) View.INVISIBLE else View.VISIBLE }
                )
            }
            when {
                browser.isLoadFailed -> Box(
                    modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center
                ) {
                    YouTubeProblemState(YouTubeProblem.OFFLINE, onRetry = browser::reload)
                }
                browser.isHidden -> SignInWaiting()
            }
        }
    }
}

/** Shows whose page it is, because that is where the password goes. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AddressBar(browser: SignInBrowser, onClose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilledIconButton(
            onClick = onClose,
            shapes = IconButtonDefaults.shapes(),
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface
            )
        ) {
            Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cancel))
        }
        Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, end = 8.dp).size(16.dp)
        )
        // The end of a host says whose it is.
        Text(
            text = browser.host,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.StartEllipsis,
            modifier = Modifier.weight(1f)
        )
    }
    Box(Modifier.fillMaxWidth().height(4.dp)) {
        if (browser.progress < 100) {
            LinearProgressIndicator(progress = { browser.progress / 100f }, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** The WebView of one attempt to sign in. Its addresses name the user's employer, so none is logged. */
@Stable
private class SignInBrowser(
    private val traces: YouTubeSignInTraces,
    private val onFailed: (YouTubeSignInFailure) -> Unit,
) {
    private var webView: WebView? = null
    private var isDesktop = false
    private var address by mutableStateOf(SIGN_IN_URL)
    private var isMusicShown by mutableStateOf(false)
    private var isStopped by mutableStateOf(false)

    var progress by mutableIntStateOf(0)
        private set
    var isLoadFailed by mutableStateOf(false)
        private set
    val host: String by derivedStateOf { address.toHttpUrlOrNull()?.host.orEmpty() }
    val isAtYouTubeMusic: Boolean by derivedStateOf { isMusicShown && !isLoadFailed }
    val isHidden: Boolean by derivedStateOf { isMusicShown || isLoadFailed || isStopped }

    fun createView(context: Context): View {
        val view = try {
            WebView(context)
        } catch (e: RuntimeException) {
            // None is installed, it is turned off, or it is being updated.
            Timber.w(e, "No WebView for the sign-in page")
            onFailed(YouTubeSignInFailure.NO_WEB_VIEW)
            return View(context)
        }
        traces.onWebViewStarted()
        webView = view
        configure(view)
        return view
    }

    /** Loads the page once an earlier attempt has left nothing in the WebView. */
    suspend fun open() {
        if (webView == null) return
        traces.clearWebView()
        if (!isStopped) webView?.loadUrl(SIGN_IN_URL)
    }

    /** Ends everything the page does. Safe to call again. */
    fun stop() {
        if (isStopped) return
        isStopped = true
        webView?.run {
            stopLoading()
            loadUrl("about:blank")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(view: WebView) {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setGeolocationEnabled(false)
            // Without windows of their own, popups open in this view.
            setSupportMultipleWindows(false)
        }
        // The page is laid out above the keyboard already; the view must not make room a second time.
        ViewCompat.setOnApplyWindowInsetsListener(view) { _, _ -> WindowInsetsCompat.CONSUMED }
        view.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress = newProgress
            }
        }
        view.webViewClient = Client()
        // Their requests do not pass through the client.
        ServiceWorkerController.getInstance().serviceWorkerWebSettings.blockNetworkLoads = true
    }

    fun goBack(): Boolean {
        val view = webView?.takeIf { it.canGoBack() } ?: return false
        isLoadFailed = false
        view.goBack()
        return true
    }

    fun reload() {
        isLoadFailed = false
        webView?.reload()
    }

    /** Null when YouTube Music does not name an account in time. */
    suspend fun awaitSession(): YouTubeWebSession? = withTimeoutOrNull(SESSION_TIMEOUT_MS) {
        var session = readSession()
        while (session == null) {
            delay(SESSION_POLL_MS)
            session = readSession()
        }
        session
    }

    private suspend fun readSession(): YouTubeWebSession? {
        val view = webView ?: return null
        val answer = suspendCancellableCoroutine<String> { continuation ->
            view.evaluateJavascript(SESSION_SCRIPT) { continuation.resume(it) }
        }
        val cookies = CookieManager.getInstance().getCookie(MUSIC_URL) ?: return null
        return if (YouTubeLogin.canSign(cookies)) youTubeSessionOf(cookies, answer) else null
    }

    /** What the page stored is left to [traces]. */
    fun close() {
        val view = webView ?: return
        webView = null
        view.stopLoading()
        view.clearCache(true)
        view.clearFormData()
        view.clearHistory()
        view.destroy()
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            request.isForMainFrame && isTurnedAway(view, request.url.toString())

        // Not on the main thread. An empty answer, without asking the network.
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (maySendFromSignIn(request.url.toString(), request.isForMainFrame)) return null
            return WebResourceResponse(
                "text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0))
            )
        }

        // A form that is sent does not ask shouldOverrideUrlLoading.
        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (!isYouTubeMusicPage(url)) isMusicShown = false
            if (url == "about:blank" || !isTurnedAway(view, url)) address = url
        }

        // YouTube Music changes its address without loading a page, and may never finish loading one.
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = onShown(url)

        override fun onPageFinished(view: WebView, url: String) = onShown(url)

        private fun onShown(url: String) {
            address = url
            isMusicShown = isYouTubeMusicPage(url)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) isLoadFailed = true
        }

        // Such a view takes no other call than destroy.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            webView = null
            view.destroy()
            onFailed(YouTubeSignInFailure.UNFINISHED)
            return true
        }

        /** Whether the page at [url] stays closed. */
        private fun isTurnedAway(view: WebView, url: String): Boolean {
            val navigation = signInNavigationOf(url)
            if (navigation == SignInNavigation.OPEN) return false
            view.stopLoading()
            if (navigation == SignInNavigation.OPEN_AS_DESKTOP) openAsDesktop(view)
            return true
        }

        private fun openAsDesktop(view: WebView) {
            if (isDesktop) {
                onFailed(YouTubeSignInFailure.UNFINISHED)
                return
            }
            isDesktop = true
            view.settings.userAgentString = desktopUserAgent(view.settings.userAgentString)
            view.loadUrl(MUSIC_URL)
        }
    }
}
