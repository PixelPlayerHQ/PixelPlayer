package com.pixel.player.baselineprofile

import android.util.Log
import android.view.KeyEvent
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import java.util.regex.Pattern
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records the startup and baseline profiles.
 *
 * The device needs a library with albums, artists, genres, a playlist and, within the first
 * [LYRICS_SEARCH_SONGS] songs, one with stored lyrics. A screen that cannot be reached fails the
 * test, because a profile recorded without it looks complete and is not.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generateStartupProfile() {
        val packageName = benchmarkTargetPackageName()

        rule.collect(
            packageName = packageName,
            includeInStartupProfile = true,
            maxIterations = 5,
            stableIterations = 3
        ) {
            setupBenchmarkPermissions(packageName)
            pressHome()
            killProcess()
            startActivityAndWait { intent -> intent.putExtra(BENCHMARK_EXTRA, true) }
            waitForAppForeground("Startup profile", packageName)
            waitForHome("Startup profile")
            pressHome()
        }
    }

    @Test
    fun generateBaselineProfile() {
        val packageName = benchmarkTargetPackageName()

        rule.collect(
            packageName = packageName,
            includeInStartupProfile = false,
            maxIterations = 5,
            stableIterations = 3
        ) {
            launchWithSongReady(packageName, "Baseline profile")
            journey("Home") { homeJourney() }
            journey("Settings") { settingsJourney() }
            journey("Library") { libraryJourney() }
            journey("Search") { searchJourney() }
            journey("Player") { playerJourney() }
            pressHome()
        }
    }

    private fun MacrobenchmarkScope.journey(name: String, block: MacrobenchmarkScope.() -> Unit) {
        Log.d(TAG, "Journey: $name")
        returnToMainTabs()
        block()
        returnToMainTabs()
    }

    /** The sections depend on the listening history, so a missing one is only logged. */
    private fun MacrobenchmarkScope.homeJourney() {
        openHomeTab()
        // In the order of the page, because the search for a link only scrolls down.
        listOf(
            "presentation_batch_g_daily_mix_see_all",
            "home_cd_show_all_recently_played",
            "presentation_batch_g_stats_overview_title"
        ).forEach { link ->
            val target = scrollTo(appString(link))
            if (target == null) {
                Log.w(TAG, "Home has no '$link'")
            } else {
                click(target)
                requireDetailPage("Home link '$link'")
                scrollDownAndUp()
                returnToMainTabs()
            }
        }
    }

    private fun MacrobenchmarkScope.settingsJourney() {
        openHomeTab()
        val settings = findByTextOrDescription(appString("settings_top_bar_title"), SHORT_WAIT_MS)
            ?: notReached("the Settings button on Home")
        click(settings)
        requireDetailPage("Settings")
        scrollDownAndUp()

        listOf(
            "settings_category_library",
            "settings_category_appearance",
            "settings_category_playback",
            "settings_category_equalizer",
            "settings_category_behavior",
            "setcat_lyrics"
        ).forEach { row ->
            // Only the main list shows the subtitle, so it tells the list from the opened page.
            val subtitle = appString("${row}_subtitle")
            val title = scrollTo(appString("${row}_title")) ?: notReached("the settings row '$row'")
            click(title)
            if (!waitUntil(SCREEN_WAIT_MS) { !hasTextOrDescription(subtitle) }) notReached("the settings page '$row'")
            scrollDownAndUp()
            pressBack()
            if (!waitUntil(SCREEN_WAIT_MS) { hasTextOrDescription(subtitle) }) notReached("Settings after '$row'")
        }
    }

    private fun MacrobenchmarkScope.libraryJourney() {
        openLibrarySongs()
        scrollDownAndUp()
        findByTextOrDescription(appString("cd_sort_options"), SHORT_WAIT_MS)?.let { sort ->
            click(sort)
            scrollDown()
            // The sheet has its own window, so the navigation bar behind it still counts as visible.
            pressBack()
        }

        listOf(
            "library_tab_albums",
            "library_tab_artists",
            "library_tab_playlists",
            "library_tab_genres"
        ).forEach { tab ->
            openLibraryPage(appString(tab), towardFirstTab = false)
            scrollDownAndUp()
            openFirstRow(tab)
            scrollDownAndUp()
            returnToMainTabs()
        }
    }

    private fun MacrobenchmarkScope.searchJourney() {
        openHomeTab()
        val tab = findByTextOrDescription(appString("search"), SHORT_WAIT_MS) ?: notReached("the Search tab")
        click(tab)
        scrollDownAndUp()
        val field = findByTextOrDescription(appString("search_placeholder"), SHORT_WAIT_MS)
            ?: notReached("the search field")
        click(field)
        executeBenchmarkShellCommand("input text a")
        device.pressKeyCode(KeyEvent.KEYCODE_ENTER)
        Thread.sleep(SHORT_WAIT_MS)
        scrollDownAndUp()
    }

    private fun MacrobenchmarkScope.playerJourney() {
        openHomeTab()
        val miniPlayer = findSheet(SheetState.COLLAPSED, SHORT_WAIT_MS) ?: notReached("the mini player")
        click(miniPlayer)
        requireSheetState(SheetState.EXPANDED, "the player journey")
        startPlayback()

        val left = (device.displayWidth * 0.2f).toInt()
        val right = (device.displayWidth * 0.8f).toInt()
        val coverY = (device.displayHeight * 0.45f).toInt()
        swipe(right, coverY, left, coverY, steps = 30)
        swipe(left, coverY, right, coverY, steps = 30)
        clickPlayerButton("next_track")
        clickPlayerButton("previous_track")

        clickPlayerButton("presentation_batch_g_player_cd_queue")
        val queueActions = appString("presentation_batch_e_cd_queue_actions")
        if (findByTextOrDescription(queueActions, SCREEN_WAIT_MS) == null) notReached("the queue")
        scrollDown()
        scrollUp()
        pressBack()
        if (!waitUntil(SCREEN_WAIT_MS) { !hasTextOrDescription(queueActions) }) notReached("the player after the queue")

        openLyrics()
        scrollDownAndUp()
        Thread.sleep(LYRICS_PLAYBACK_MS)
        pausePlayback()
    }

    /** Goes through the queue to a song with lyrics; for the others the button opens a search dialog. */
    private fun MacrobenchmarkScope.openLyrics() {
        repeat(LYRICS_SEARCH_SONGS) {
            clickPlayerButton("presentation_batch_g_player_cd_lyrics")
            if (findByTextOrDescription(appString("presentation_batch_g_lyrics_cd_options"), SHORT_WAIT_MS) != null) return
            pressBack()
            requireSheetState(SheetState.EXPANDED, "the search for a song with lyrics")
            clickPlayerButton("next_track")
        }
        notReached("the lyrics of any of $LYRICS_SEARCH_SONGS songs")
    }

    private fun MacrobenchmarkScope.clickPlayerButton(name: String) {
        click(findByTextOrDescription(appString(name), SHORT_WAIT_MS) ?: notReached("the player button '$name'"))
    }

    /** Taps the rows in the middle of the screen until one opens its page. */
    private fun MacrobenchmarkScope.openFirstRow(tab: String) {
        repeat(ROW_ATTEMPTS) { index ->
            val row = rowTexts().getOrNull(index) ?: return@repeat
            click(row)
            if (waitUntil(SHORT_WAIT_MS) { !isNavigationBarVisible() }) {
                requireDetailPage("a row of '$tab'")
                return
            }
        }
        notReached("a page from '$tab'")
    }

    /** Texts in the middle of the screen, from top to bottom. */
    private fun MacrobenchmarkScope.rowTexts(): List<UiObject2> {
        val rows = (device.displayHeight * 0.35f).toInt()..(device.displayHeight * 0.75f).toInt()
        return device.findObjects(By.pkg(benchmarkTargetPackageName()).text(ANY_TEXT))
            // The node is gone if its row was recycled after the lookup.
            .mapNotNull { node -> runCatching { node to node.visibleCenter.y }.getOrNull() }
            .filter { (_, y) -> y in rows }
            .sortedBy { (_, y) -> y }
            .map { (node, _) -> node }
    }

    private fun MacrobenchmarkScope.requireDetailPage(context: String) {
        val back = appString("auth_cd_back")
        if (!waitUntil(SCREEN_WAIT_MS) { !isNavigationBarVisible() && hasTextOrDescription(back) }) notReached(context)
    }

    private fun MacrobenchmarkScope.returnToMainTabs() {
        repeat(MAX_BACK_PRESSES) {
            if (waitUntil(SHORT_WAIT_MS) { isNavigationBarVisible() }) return
            pressBack()
        }
        if (!waitUntil(SHORT_WAIT_MS) { isNavigationBarVisible() }) notReached("the navigation bar")
    }

    private fun MacrobenchmarkScope.isNavigationBarVisible(): Boolean =
        !isExpandedSheetShown() && MAIN_TABS.all { hasTextOrDescription(appString(it)) }

    private fun MacrobenchmarkScope.isExpandedSheetShown(): Boolean =
        findSheet(SheetState.EXPANDED, timeoutMs = 50L) != null

    /** Scrolls down until [pattern] is clear of the top bar and the mini player. */
    private fun MacrobenchmarkScope.scrollTo(pattern: Pattern): UiObject2? {
        val reachable = (device.displayHeight * 0.12f).toInt()..(device.displayHeight * 0.76f).toInt()
        repeat(SCROLL_ATTEMPTS) {
            findByTextOrDescription(pattern, TINY_WAIT_MS)
                ?.takeIf { target -> runCatching { target.visibleCenter.y in reachable }.getOrDefault(false) }
                ?.let { return it }
            // Slow enough not to fling past the target.
            scroll(fromFraction = 0.6f, toFraction = 0.4f, steps = 150)
        }
        return null
    }

    private fun MacrobenchmarkScope.scrollDownAndUp() {
        scrollDown()
        scrollUp()
    }

    private fun MacrobenchmarkScope.scrollDown() = scroll(fromFraction = 0.7f, toFraction = 0.35f)

    private fun MacrobenchmarkScope.scrollUp() = scroll(fromFraction = 0.35f, toFraction = 0.7f)

    private fun MacrobenchmarkScope.scroll(fromFraction: Float, toFraction: Float, steps: Int = 40) {
        val x = device.displayWidth / 2
        swipe(
            x,
            (device.displayHeight * fromFraction).toInt(),
            x,
            (device.displayHeight * toFraction).toInt(),
            steps = steps
        )
    }

    private fun MacrobenchmarkScope.notReached(target: String): Nothing =
        throw IllegalStateException("Could not reach $target. Visible UI: ${visibleUiSnapshot()}")

    private fun appString(name: String): Pattern = appStringPattern(name, NO_MATCH)

    private companion object {
        private const val TAG = "BaselineProfileGenerator"
        private const val SCROLL_ATTEMPTS = 16
        private const val ROW_ATTEMPTS = 4
        private const val MAX_BACK_PRESSES = 6
        private const val LYRICS_SEARCH_SONGS = 15
        private const val LYRICS_PLAYBACK_MS = 5_000L
        private val MAIN_TABS = listOf("tab_home", "search", "tab_library")
        private val ANY_TEXT: Pattern = Pattern.compile("(?s).+")
        private val NO_MATCH: Pattern = Pattern.compile("(?!)")
    }
}
