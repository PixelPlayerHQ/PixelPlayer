package com.pixel.player.baselineprofile

import android.content.Intent
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import java.util.Locale
import java.util.regex.Pattern

internal enum class SheetState { COLLAPSED, EXPANDED }

private const val IDLE_WAIT_MS = 2_000L
private const val DEFAULT_WAIT_MS = 900L
internal const val TINY_WAIT_MS = 500L
internal const val SHORT_WAIT_MS = 1_500L
private const val BENCHMARK_REBUILD_WAIT_MS = 20_000L
private const val ANIMATION_WAIT_MS = 360L
private const val SHEET_STATE_WAIT_MS = 3_000L
internal const val SCREEN_WAIT_MS = 10_000L
private const val PLAYBACK_WAIT_MS = 5_000L
private const val SONG_RESTART_WAIT_MS = 1_000L

private const val BENCHMARK_REBUILD_DATABASE_EXTRA = "benchmark_rebuild_database"

/** Upper bound for the swipes that look for the Songs tab; the app has seven library tabs. */
private const val LIBRARY_TAB_COUNT = 7

// android.media.session.PlaybackState values, as `dumpsys media_session` prints them.
private const val STATE_PAUSED = 2
private const val STATE_PLAYING = 3

/** `state=PLAYING(3)` on recent Android versions, `state=3` on older ones. */
private val PLAYBACK_STATE = Regex("""state=(?:[A-Z_]+\()?(\d+)""")

private var libraryRebuiltForThisRun = false

// Fallback signals for each sheet state. They only cover English and Spanish.
private val EXPANDED_PLAYER_ANCHOR_PATTERN = pattern(
    "Collapse player|Contraer reproductor|Now Playing|Reproduciendo"
)
private val COLLAPSED_PLAYER_ANCHOR_PATTERN = pattern(
    "Album art of|Car[aá]tula de|Anterior|Pausar|Reproducir|Siguiente"
)
private val HOME_TAB_PATTERN = pattern("Home|Inicio")
private val BACK_PATTERN = exactPattern("Back|Atr[aá]s")
private val LIBRARY_TAB_PATTERN = pattern("Library|Biblioteca")
private val COLLAPSE_PLAYER_PATTERN = exactPattern("Collapse player|Contraer reproductor")
private val DISMISS_DIALOG_PATTERN = exactPattern("Got it|Entendido|Aceptar|OK")
private val EMPTY_LIBRARY_PATTERN = pattern(
    "No songs|No valid songs|Sin canciones|No se encontraron canciones|Empty"
)
private val ANY_TEXT_PATTERN = Pattern.compile("(?s).+")

private fun pattern(alternatives: String): Pattern =
    Pattern.compile(".*($alternatives).*", Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)

internal fun exactPattern(alternatives: String): Pattern =
    Pattern.compile("^($alternatives)$", Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE)

private val appStringPatterns = mutableMapOf<String, Pattern>()

/**
 * Matches the app string resource [name] in every language, so that a benchmark does not depend on
 * the language of the device or the app. [fallback] is used if the installed build has no such string.
 */
internal fun appStringPattern(name: String, fallback: Pattern): Pattern =
    appStringPatterns.getOrPut(name) {
        val packageName = benchmarkTargetPackageName()
        val appContext = InstrumentationRegistry.getInstrumentation().context
            .createPackageContext(packageName, 0)
        val id = appContext.resources.getIdentifier(name, "string", packageName)
        if (id == 0) return@getOrPut fallback

        val translations = (appContext.assets.locales.filter { it.isNotEmpty() } + "en")
            .flatMapTo(mutableSetOf()) { tag ->
                val locale = Locale.forLanguageTag(tag)
                val configuration = Configuration(appContext.resources.configuration)
                configuration.setLocale(locale)
                val text = appContext.createConfigurationContext(configuration).getString(id)
                // Library tabs show their title in upper case, which case-insensitive matching
                // does not cover in Turkish.
                listOf(text, text.uppercase(locale))
            }
        Pattern.compile(translations.joinToString("|") { Pattern.quote(it) })
    }

/** Starts the app in a new process and leaves it with a song loaded and the player sheet collapsed. */
internal fun MacrobenchmarkScope.launchWithSongReady(packageName: String, context: String) {
    val shouldRebuildLibrary = !libraryRebuiltForThisRun
    setupBenchmarkPermissions(packageName)
    pressHome()
    killProcess()
    startActivityAndWait { intent ->
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
        intent.putExtra(BENCHMARK_EXTRA, true)
        intent.putExtra(BENCHMARK_REBUILD_DATABASE_EXTRA, shouldRebuildLibrary)
    }
    waitForTargetPackageVisible(packageName)
    waitForAppForeground(context, packageName)
    device.waitForIdle(IDLE_WAIT_MS)
    assertDeviceMediaStoreHasAudio()
    dismissBenchmarkBlockingDialogs()
    if (shouldRebuildLibrary) {
        Thread.sleep(BENCHMARK_REBUILD_WAIT_MS)
        dismissBenchmarkBlockingDialogs()
    }
    ensureSongIsReady()
    libraryRebuiltForThisRun = true
}

private fun MacrobenchmarkScope.assertDeviceMediaStoreHasAudio() {
    val firstAudioRow = executeBenchmarkShellCommand(
        "content query --uri content://media/external/audio/media --projection _id:title"
    )
    if (!firstAudioRow.contains("Row:")) {
        throw IllegalStateException(
            "Player benchmarks need real audio in MediaStore before they can measure the " +
                "real player path. MediaStore query returned: $firstAudioRow"
        )
    }
}

private fun MacrobenchmarkScope.dismissBenchmarkBlockingDialogs() {
    repeat(3) {
        val button = findByTextOrDescription(DISMISS_DIALOG_PATTERN, TINY_WAIT_MS) ?: return
        click(button)
        Thread.sleep(DEFAULT_WAIT_MS)
    }
}

private fun MacrobenchmarkScope.ensureSongIsReady() {
    if (isCollapsedSheetVisible()) return
    if (isExpandedSheetVisible()) {
        collapseExpandedPlayer()
        waitForSheetState(SheetState.COLLAPSED, "collapsing existing player during setup")
        return
    }

    openLibraryTab()
    waitForLibraryContent()
    tap(device.displayWidth / 2, (device.displayHeight * 0.30f).toInt())
    waitForAnySheetState("after selecting the first library song")

    if (isExpandedSheetVisible()) {
        collapseExpandedPlayer()
        waitForSheetState(SheetState.COLLAPSED, "collapsing newly selected song")
    }

    if (!isCollapsedSheetVisible()) {
        throw IllegalStateException(
            "A library row was tapped, but the real UnifiedPlayerSheetV2 mini-player did not appear. " +
                "Visible UI: ${visibleUiSnapshot()}"
        )
    }
}

/** Plays the current song from its beginning, so that no song change falls inside a measurement. */
internal fun MacrobenchmarkScope.startPlayback() {
    setPlaying(true)
    executeBenchmarkShellCommand("cmd media_session dispatch previous")
    Thread.sleep(SONG_RESTART_WAIT_MS)
    if (!waitForPlaybackState(STATE_PLAYING)) {
        throw IllegalStateException("Playback stopped after restarting the song. Visible UI: ${visibleUiSnapshot()}")
    }
}

internal fun MacrobenchmarkScope.pausePlayback() = setPlaying(false)

/**
 * Uses the media session instead of the player's buttons: it works from every screen, and the
 * session's own state shows whether it worked.
 */
private fun MacrobenchmarkScope.setPlaying(playing: Boolean) {
    val state = if (playing) STATE_PLAYING else STATE_PAUSED
    executeBenchmarkShellCommand("cmd media_session dispatch ${if (playing) "play" else "pause"}")
    if (waitForPlaybackState(state)) return

    // Another media app can own the media keys, so try the player's button before giving up.
    val button = if (playing) {
        appStringPattern("cd_play", exactPattern("Play|Reproducir"))
    } else {
        appStringPattern("cd_pause", exactPattern("Pause|Pausar"))
    }
    findByTextOrDescription(button, SHORT_WAIT_MS)?.let { click(it) }
    if (waitForPlaybackState(state)) return

    throw IllegalStateException(
        "Could not get the app's media session to playback state $state; it is ${playbackState()}. " +
            "Visible UI: ${visibleUiSnapshot()}"
    )
}

internal fun MacrobenchmarkScope.assertPlaying(playing: Boolean, context: String) {
    val expected = if (playing) STATE_PLAYING else STATE_PAUSED
    val actual = playbackState()
    if (actual != expected) {
        throw IllegalStateException("$context: expected playback state $expected, but it is $actual")
    }
}

private fun MacrobenchmarkScope.waitForPlaybackState(state: Int): Boolean =
    waitUntil(PLAYBACK_WAIT_MS) { playbackState() == state }

private fun MacrobenchmarkScope.playbackState(): Int? {
    val targetPackage = "package=${benchmarkTargetPackageName()}"
    var isTargetSession = false
    executeBenchmarkShellCommand("dumpsys media_session").lineSequence().map { it.trim() }.forEach { line ->
        if (line.startsWith("package=")) {
            isTargetSession = line == targetPackage
        } else if (isTargetSession) {
            PLAYBACK_STATE.find(line)?.let { return it.groupValues[1].toInt() }
        }
    }
    return null
}

internal fun MacrobenchmarkScope.collapseExpandedPlayer() {
    findByTextOrDescription(COLLAPSE_PLAYER_PATTERN, SHORT_WAIT_MS)?.let {
        click(it)
        return
    }
    pressBack()
}

internal fun MacrobenchmarkScope.openHomeTab() {
    val homeTab = appStringPattern("tab_home", HOME_TAB_PATTERN)
    findByTextOrDescription(homeTab, SHORT_WAIT_MS)?.let {
        click(it)
        Thread.sleep(DEFAULT_WAIT_MS)
        return
    }
    repeat(4) {
        if (!hasTextOrDescription(BACK_PATTERN)) return@repeat
        device.pressKeyCode(KeyEvent.KEYCODE_BACK)
        Thread.sleep(DEFAULT_WAIT_MS)
        findByTextOrDescription(homeTab, TINY_WAIT_MS)?.let { home ->
            click(home)
            Thread.sleep(DEFAULT_WAIT_MS)
            return
        }
    }
    tap((device.displayWidth * 0.18f).toInt(), (device.displayHeight * 0.94f).toInt())
    Thread.sleep(DEFAULT_WAIT_MS)
}

/** Waits for the top of Home: the mix header, or the message that replaces it while there is no mix. */
internal fun MacrobenchmarkScope.waitForHome(context: String) {
    val mixTitle = appStringPattern("home_your_mix_title", exactPattern("Your\\sMix|Tu\\sMix"))
    val emptyTitle = appStringPattern("home_empty_placeholder_title", exactPattern("No data to show yet"))
    if (!waitUntil(SCREEN_WAIT_MS) { hasTextOrDescription(mixTitle) || hasTextOrDescription(emptyTitle) }) {
        throw IllegalStateException("$context: Home is not on screen. Visible UI: ${visibleUiSnapshot()}")
    }
}

private fun MacrobenchmarkScope.openLibraryTab() {
    findByTextOrDescription(appStringPattern("tab_library", LIBRARY_TAB_PATTERN), SHORT_WAIT_MS)?.let {
        click(it)
        Thread.sleep(DEFAULT_WAIT_MS)
        return
    }
    tap((device.displayWidth * 0.82f).toInt(), (device.displayHeight * 0.94f).toInt())
    Thread.sleep(DEFAULT_WAIT_MS)
}

private fun MacrobenchmarkScope.waitForLibraryContent() {
    repeat(75) {
        Thread.sleep(DEFAULT_WAIT_MS)
        if (!hasTextOrDescription(EMPTY_LIBRARY_PATTERN)) return
        swipe(
            device.displayWidth / 2,
            (device.displayHeight * 0.72f).toInt(),
            device.displayWidth / 2,
            (device.displayHeight * 0.28f).toInt(),
            steps = 35
        )
    }
    throw IllegalStateException("Library stayed empty after rebuild. Visible UI: ${visibleUiSnapshot()}")
}

/** Opens Library on its Songs tab, whichever tab the app opens it on, and waits for the songs. */
internal fun MacrobenchmarkScope.openLibrarySongs() {
    openLibraryTab()
    waitForLibraryContent()
    openLibraryPage(appStringPattern("library_tab_songs", exactPattern("Songs|Canciones")), towardFirstTab = true)
}

/** Opens the library tab called [title] from another one and waits for its rows. */
internal fun MacrobenchmarkScope.openLibraryPage(title: Pattern, towardFirstTab: Boolean) {
    var attempts = 0
    while (!isLibraryPageShown(title)) {
        if (attempts++ == LIBRARY_TAB_COUNT) {
            throw IllegalStateException("Could not open the library tab $title. Visible UI: ${visibleUiSnapshot()}")
        }
        val tab = findByTextOrDescription(title, TINY_WAIT_MS)
        if (tab != null) {
            click(tab)
        } else {
            // The tab is scrolled out of the tab row, or the title pill replaces the row.
            val y = device.displayHeight / 2
            val left = (device.displayWidth * 0.15f).toInt()
            val right = (device.displayWidth * 0.85f).toInt()
            if (towardFirstTab) swipe(left, y, right, y, steps = 20) else swipe(right, y, left, y, steps = 20)
        }
        Thread.sleep(DEFAULT_WAIT_MS)
    }
    if (!waitUntil(SCREEN_WAIT_MS) { visibleRowTexts().isNotEmpty() }) {
        throw IllegalStateException("The library tab $title is empty. Visible UI: ${visibleUiSnapshot()}")
    }
}

/** With the tab row, the tab must be the selected one; the title pill only ever shows the current one. */
private fun MacrobenchmarkScope.isLibraryPageShown(tabTitle: Pattern): Boolean {
    val selectedTabs = device.findObjects(By.selected(true))
        .filter { belongsToTargetPackage(it) }
        .map { it.visibleBounds }
    return device.findObjects(By.text(tabTitle))
        .filter { belongsToTargetPackage(it) }
        .map { it.visibleBounds }
        .any { title ->
            val selectedInRow = selectedTabs.firstOrNull { title.centerY() in it.top..it.bottom }
            selectedInRow == null || selectedInRow.contains(title)
        }
}

/** Texts in the middle of the screen, clear of the library header, the mini player and the navigation bar. */
internal fun MacrobenchmarkScope.visibleRowTexts(): Set<String> {
    val rows = (device.displayHeight * 0.35f).toInt()..(device.displayHeight * 0.75f).toInt()
    return device.findObjects(By.pkg(benchmarkTargetPackageName()).text(ANY_TEXT_PATTERN))
        .mapNotNullTo(mutableSetOf()) { node ->
            // The node is gone if its row was recycled after the lookup.
            runCatching { node.text.takeIf { node.visibleCenter.y in rows } }.getOrNull()
        }
}

internal fun MacrobenchmarkScope.waitForSheetState(state: SheetState, context: String) {
    val reached = waitUntil(SHEET_STATE_WAIT_MS) {
        when (state) {
            SheetState.EXPANDED -> isExpandedSheetVisible()
            SheetState.COLLAPSED -> isCollapsedSheetVisible()
        }
    }
    if (!reached) {
        throw IllegalStateException(
            "Timed out waiting for UnifiedPlayerSheetV2 state $state during $context. " +
                "Visible UI: ${visibleUiSnapshot()}"
        )
    }
}

/**
 * Like [waitForSheetState], but only the sheet's own tag counts. The text fallbacks there also match
 * other screens: the current song's row in Library is described as "Now playing" too.
 */
internal fun MacrobenchmarkScope.requireSheetState(state: SheetState, context: String) {
    if (findSheet(state, SHEET_STATE_WAIT_MS) == null) {
        throw IllegalStateException(
            "The player sheet is not $state during $context. Visible UI: ${visibleUiSnapshot()}"
        )
    }
}

internal fun MacrobenchmarkScope.findSheet(state: SheetState, timeoutMs: Long): UiObject2? =
    findByResourceId(
        when (state) {
            SheetState.EXPANDED -> SHEET_EXPANDED_RESOURCE_ID
            SheetState.COLLAPSED -> SHEET_COLLAPSED_RESOURCE_ID
        },
        timeoutMs
    )

internal fun MacrobenchmarkScope.waitForAnySheetState(context: String) {
    if (!waitUntil(SHEET_STATE_WAIT_MS) { isCollapsedSheetVisible() || isExpandedSheetVisible() }) {
        throw IllegalStateException(
            "Timed out waiting for UnifiedPlayerSheetV2 to appear during $context. " +
                "Visible UI: ${visibleUiSnapshot()}"
        )
    }
}

internal inline fun waitUntil(timeoutMs: Long, condition: () -> Boolean): Boolean {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        if (condition()) return true
        Thread.sleep(100L)
    }
    return false
}

internal fun MacrobenchmarkScope.findByTextOrDescription(pattern: Pattern, timeoutMs: Long): UiObject2? {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        val target = device.findObjects(By.desc(pattern))
            .firstOrNull { belongsToTargetPackage(it) }
            ?: device.findObjects(By.text(pattern))
                .firstOrNull { belongsToTargetPackage(it) }
        if (target != null) return target
        Thread.sleep(100L)
    }
    return null
}

internal fun MacrobenchmarkScope.hasTextOrDescription(pattern: Pattern): Boolean {
    return device.findObjects(By.desc(pattern)).any { belongsToTargetPackage(it) } ||
        device.findObjects(By.text(pattern)).any { belongsToTargetPackage(it) }
}

internal fun MacrobenchmarkScope.findByResourceId(resourceId: String, timeoutMs: Long): UiObject2? {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        device.findObjects(By.res(resourceId))
            .firstOrNull { belongsToTargetPackage(it) }
            ?.let { return it }
        Thread.sleep(100L)
    }
    return null
}

private fun MacrobenchmarkScope.hasResourceId(resourceId: String): Boolean =
    device.findObjects(By.res(resourceId)).any { belongsToTargetPackage(it) }

internal fun MacrobenchmarkScope.isExpandedSheetVisible(): Boolean =
    hasResourceId(SHEET_EXPANDED_RESOURCE_ID) || hasTextOrDescription(EXPANDED_PLAYER_ANCHOR_PATTERN)

private fun MacrobenchmarkScope.isCollapsedSheetVisible(): Boolean =
    hasResourceId(SHEET_COLLAPSED_RESOURCE_ID) ||
        (!isExpandedSheetVisible() && hasTextOrDescription(COLLAPSED_PLAYER_ANCHOR_PATTERN))

internal fun MacrobenchmarkScope.visibleUiSnapshot(): String {
    val descriptions = device.findObjects(By.pkg(benchmarkTargetPackageName()))
        .asSequence()
        .mapNotNull { node ->
            runCatching { node.text ?: node.contentDescription }.getOrNull()
        }
        .filter { it.isNotBlank() }
        .take(24)
        .joinToString(separator = " | ")
    return descriptions.ifBlank { "<no text or content descriptions exposed>" }
}

internal fun MacrobenchmarkScope.click(target: UiObject2) {
    val objectPackage = runCatching { target.applicationPackage.orEmpty() }.getOrDefault("")
    if (objectPackage.isNotBlank() && objectPackage != benchmarkTargetPackageName()) {
        throw IllegalStateException("Refusing to click non-target package $objectPackage")
    }
    val center = runCatching { target.visibleCenter }.getOrNull() ?: return
    tap(center.x, center.y)
}

private fun belongsToTargetPackage(node: UiObject2): Boolean =
    runCatching { node.applicationPackage == benchmarkTargetPackageName() }.getOrDefault(false)

internal fun MacrobenchmarkScope.tap(x: Int, y: Int) {
    assertAppForeground("Before benchmark tap")
    device.click(x, y)
    assertAppForeground("After benchmark tap")
    Thread.sleep(DEFAULT_WAIT_MS)
}

internal fun MacrobenchmarkScope.swipe(startX: Int, startY: Int, endX: Int, endY: Int, steps: Int) {
    assertAppForeground("Before benchmark swipe")
    device.swipe(startX, startY, endX, endY, steps)
    assertAppForeground("After benchmark swipe")
    Thread.sleep(ANIMATION_WAIT_MS)
}

internal fun MacrobenchmarkScope.pressBack() {
    assertAppForeground("Before benchmark back")
    device.pressKeyCode(KeyEvent.KEYCODE_BACK)
    Thread.sleep(ANIMATION_WAIT_MS)
    assertAppForeground("After benchmark back")
}
