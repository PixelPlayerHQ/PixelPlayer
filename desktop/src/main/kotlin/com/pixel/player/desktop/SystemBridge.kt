package com.pixel.player.desktop

import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.language.appLanguage
import dev.nucleusframework.core.runtime.NativeLibraryLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The functions of native/src/system.mm. Paths are UTF-8. */
private object SystemBridge {
    init {
        check(NativeLibraryLoader.load("pixelplayer_engine", SystemBridge::class.java))
    }

    @JvmStatic external fun isMotionReduced(): Boolean
    @JvmStatic external fun setIcon(path: ByteArray)
    @JvmStatic external fun hide(what: Int)
    @JvmStatic external fun languages(): ByteArray
    @JvmStatic external fun timeOfDay(ms: Long, language: ByteArray): ByteArray
    @JvmStatic external fun chooseFolder(message: ByteArray): ByteArray?
    @JvmStatic external fun choosePlaylist(message: ByteArray): ByteArray?
    @JvmStatic external fun choosePlaylistTarget(name: ByteArray): ByteArray?
}

/** "Reduce motion" in the accessibility settings of macOS. */
internal suspend fun isMotionReduced(): Boolean = withContext(Dispatchers.IO) { SystemBridge.isMotionReduced() }

/** Shows the picture at [path] in the Dock. Only for a process without a bundle, which has one of its own. */
internal fun showInDock(path: String) = SystemBridge.setIcon(path.encodeToByteArray())

/** What the app menu of every Mac app can do. */
internal fun hideApp() = SystemBridge.hide(0)
internal fun hideOtherApps() = SystemBridge.hide(1)
internal fun showAllApps() = SystemBridge.hide(2)

/** The languages that macOS prefers for this app, as tags, the first one first. */
internal fun systemLanguages(): List<String> = SystemBridge.languages().decodeToString().split('\n')

/** "23:40" or "11:40 PM" in the language of the app, with 12 or 24 hours as the system has them. [timeMs] counts from 1970. */
internal fun timeOfDay(timeMs: Long): String = SystemBridge.timeOfDay(timeMs, appLanguage.tag.encodeToByteArray()).decodeToString()

/** The system's dialog for an M3U file to read. Null when it was cancelled. */
suspend fun pickPlaylist(): String? = withContext(Dispatchers.IO) {
    SystemBridge.choosePlaylist(Strings.ImportPlaylist.encodeToByteArray())?.decodeToString()
}

/** The system's dialog for where to save a file that is called [name] at first. Null when it was cancelled. */
suspend fun pickPlaylistTarget(name: String): String? = withContext(Dispatchers.IO) {
    SystemBridge.choosePlaylistTarget(name.encodeToByteArray())?.decodeToString()
}

/** The system's dialog for one folder. Null when it was cancelled. */
suspend fun pickMusicFolder(): String? = withContext(Dispatchers.IO) {
    SystemBridge.chooseFolder(Strings.ChooseFolderTitle.encodeToByteArray())?.decodeToString()
}
