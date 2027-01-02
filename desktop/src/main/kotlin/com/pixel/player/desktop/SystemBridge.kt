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
}

/** "Reduce motion" in the accessibility settings of macOS. */
internal suspend fun isMotionReduced(): Boolean = withContext(Dispatchers.IO) { SystemBridge.isMotionReduced() }

/** The system's dialog for one folder. Null when it was cancelled. */
suspend fun pickMusicFolder(): String? = withContext(Dispatchers.IO) {
    SystemBridge.chooseFolder(Strings.ChooseFolderTitle.encodeToByteArray())?.decodeToString()
}
