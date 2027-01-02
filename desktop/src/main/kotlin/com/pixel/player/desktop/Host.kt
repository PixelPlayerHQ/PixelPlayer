package com.pixel.player.desktop

import dev.nucleusframework.core.runtime.Platform
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/**
 * What the systems do differently. All the rest of the app is the same on each of them, and a
 * difference that is not in here belongs to the engine or to the window.
 *
 * Paths have slashes everywhere, also on Windows, which takes them like its own. Only what a person
 * reads and what another program gets has the [separator] of the system.
 */
sealed class Host {
    /** What servers get to read: the name of the system, and that of the [device] in their lists. */
    abstract val label: String
    open val device: String get() = label

    /** Where the index, the scaled covers, the queue and the settings are. */
    abstract val dataFolder: Path

    /** What the names of files can't hold. */
    protected abstract val forbiddenInNames: String
    open val separator: Char get() = '/'

    /** [name] without what can't be in the name of a file. */
    fun fileName(name: String): String = String(CharArray(name.length) { if (name[it] in forbiddenInNames) '-' else name[it] })

    /** The file manager with the file at [path] selected. */
    @Throws(IOException::class)
    abstract fun showFile(path: String)

    /** A folder or file that is no music of this person, whatever is in it. */
    open fun isLeftOut(name: String): Boolean = name.startsWith('.')

    /** Whether the file system says that [path] is not meant to be seen. The name says it on most of them. */
    open fun isHidden(path: Path): Boolean = false

    /** [path] as people of this system write it. */
    open fun shown(path: String): String {
        val home = System.getProperty("user.home")
        return if (home.isNotEmpty() && path.startsWith("$home/")) "~" + path.removePrefix(home) else path
    }

    companion object {
        private var another: Host? = null

        /** Set only for pictures of how the app looks somewhere else. */
        var current: Host
            get() = another ?: when (Platform.Current) {
                Platform.MacOS -> MacHost
                Platform.Windows -> WindowsHost
                else -> LinuxHost
            }
            internal set(value) {
                another = value
            }

        /**
         * The one with a menu bar, a Dock and the buttons of the window on the left, and with Core
         * Animation to move the seek bar.
         */
        val isMac: Boolean get() = current === MacHost
    }
}

data object MacHost : Host() {
    override val label get() = "macOS"
    override val device get() = "Mac"
    override val dataFolder: Path
        get() = Path.of(System.getProperty("user.home"), "Library", "Application Support", "com.pixel.player.desktop")
    override val forbiddenInNames get() = "/:"

    override fun showFile(path: String) {
        ProcessBuilder("/usr/bin/open", "-R", path).start()
    }

    override fun isLeftOut(name: String) = super.isLeftOut(name) || name.substringAfterLast('.', "").lowercase() in PACKAGES

    /** Folders that Finder shows as one file: what is in them belongs to an app. */
    private val PACKAGES = setOf(
        "musiclibrary", "tvlibrary", "photoslibrary", "photolibrary", "migratedphotolibrary", "aplibrary", "imovielibrary", "fcpbundle", "theater",
        "app", "bundle", "framework", "plugin", "component", "vst", "vst3", "band", "logicx", "itlp", "ite", "dvdmedia", "sparsebundle",
    )
}

data object WindowsHost : Host() {
    override val label get() = "Windows"
    override val dataFolder: Path
        get() = (absoluteFolder("LOCALAPPDATA") ?: Path.of(System.getProperty("user.home"), "AppData", "Local")).resolve("PixelPlayer")
    override val forbiddenInNames get() = "\\/:*?\"<>|"
    override val separator get() = '\\'

    override fun showFile(path: String) {
        // Two arguments: Explorer wants the quotes around the path and not around both.
        ProcessBuilder("explorer.exe", "/select,", path.replace('/', separator)).start()
    }

    /** The bin of a drive has the songs in it that were deleted. */
    override fun isLeftOut(name: String) =
        super.isLeftOut(name) || name.equals("\$RECYCLE.BIN", ignoreCase = true) || name.equals("System Volume Information", ignoreCase = true)

    override fun isHidden(path: Path) = try {
        Files.getAttribute(path, "dos:hidden", NOFOLLOW_LINKS) == true
    } catch (_: IOException) {
        false
    }

    override fun shown(path: String) = path.replace('/', separator)
}

data object LinuxHost : Host() {
    override val label get() = "Linux"
    override val dataFolder: Path
        get() = (absoluteFolder("XDG_DATA_HOME") ?: Path.of(System.getProperty("user.home"), ".local", "share")).resolve("pixelplayer")
    override val forbiddenInNames get() = "/"

    /** Every file manager answers to this. Without one, whatever opens folders gets the one of the file. */
    override fun showFile(path: String) {
        val file = Path.of(path)
        // A comma would begin another file.
        val address = file.toUri().toASCIIString().replace(",", "%2C")
        val request = start(
            "dbus-send", "--session", "--print-reply", "--dest=org.freedesktop.FileManager1", "/org/freedesktop/FileManager1",
            "org.freedesktop.FileManager1.ShowItems", "array:string:$address", "string:",
        )
        val isShown = request != null && request.waitFor(ANSWER_S, TimeUnit.SECONDS) && request.exitValue() == 0
        if (!isShown) start("xdg-open", file.parent.toString()) ?: throw IOException("There is no file manager")
    }

    private fun start(vararg command: String): Process? = try {
        ProcessBuilder(*command).apply {
            redirectOutput(ProcessBuilder.Redirect.DISCARD)
            redirectError(ProcessBuilder.Redirect.DISCARD)
            // Programs of the system must not get the libraries of an AppImage.
            environment().remove("LD_LIBRARY_PATH")
        }.start()
    } catch (_: IOException) {
        null
    }

    /** What a check of the disk finds, readable only for the administrator. */
    override fun isLeftOut(name: String) = super.isLeftOut(name) || name == "lost+found"

    private const val ANSWER_S = 5L
}

/** The folder that the variable [name] names. One that depends on where the app was started does not count. */
private fun absoluteFolder(name: String): Path? = try {
    System.getenv(name)?.takeIf { it.isNotEmpty() }?.let { Path.of(it) }?.takeIf { it.isAbsolute }
} catch (_: InvalidPathException) {
    null
}
