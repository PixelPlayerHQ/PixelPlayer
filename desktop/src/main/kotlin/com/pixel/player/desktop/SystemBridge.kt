package com.pixel.player.desktop

import com.pixel.player.desktop.ui.Strings
import dev.nucleusframework.core.runtime.NativeLibraryLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The functions of native/src/system.mm. Paths are UTF-8. */
private object SystemBridge {
    init {
        check(NativeLibraryLoader.load("pixelplayer_engine", SystemBridge::class.java))
    }

    @JvmStatic external fun isMotionReduced(): Boolean
    @JvmStatic external fun chooseFolder(message: ByteArray): ByteArray?
    @JvmStatic external fun choosePlaylist(message: ByteArray): ByteArray?
    @JvmStatic external fun choosePlaylistTarget(name: ByteArray): ByteArray?
}

/** "Reduce motion" in the accessibility settings of macOS. */
internal suspend fun isMotionReduced(): Boolean = withContext(Dispatchers.IO) { SystemBridge.isMotionReduced() }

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
