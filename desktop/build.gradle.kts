import dev.nucleusframework.desktop.application.dsl.NativeImageOptimization
import dev.nucleusframework.desktop.application.dsl.TargetFormat
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.compose") version "2.5.0"
    kotlin("plugin.serialization") version "2.5.0"
    id("org.jetbrains.compose") version "1.13.0"
    id("dev.nucleusframework") version "3.0.9"
}

/** What is called differently on each system. [nucleus] and [sqlite] are their folders for its libraries. */
class HostSystem(val nucleus: String, val engine: String, val sqlite: String, val sqliteLibrary: String)

val osName: String = System.getProperty("os.name")
val isMac = osName.startsWith("Mac")
val isWindows = osName.startsWith("Windows")
val host = when {
    isMac -> HostSystem("darwin-aarch64", "libpixelplayer_engine.dylib", "osx_arm64", "libsqliteJni.dylib")
    isWindows -> HostSystem("win32-x64", "pixelplayer_engine.dll", "windows_x64", "sqliteJni.dll")
    else -> HostSystem("linux-x64", "libpixelplayer_engine.so", "linux_x64", "libsqliteJni.so")
}

val nucleusVersion = "3.0.9"
val composeVersion = "1.13.0"

// Code of the Android app that has no Android in it, compiled from where it is. Nothing is copied.
val sharedSources = listOf(
    "data/cue/CueParser.kt",
    "data/cue/CueSheet.kt",
    "data/equalizer/AdvancedAudioEffects.kt",
    "data/equalizer/Biquad.kt",
    "data/equalizer/Crossfeed.kt",
    "data/equalizer/EqualizerDsp.kt",
    "data/equalizer/EqualizerNativeDsp.kt",
    "data/equalizer/EqualizerPreset.kt",
    "data/equalizer/NightCompressor.kt",
    "data/jellyfin/model/JellyfinAlbum.kt",
    "data/jellyfin/model/JellyfinArtist.kt",
    "data/jellyfin/model/JellyfinLibrary.kt",
    "data/jellyfin/model/JellyfinLyrics.kt",
    "data/jellyfin/model/JellyfinPlaylist.kt",
    "data/jellyfin/model/JellyfinSong.kt",
    "data/media/ReplayGainTags.kt",
    "data/model/Lyrics.kt",
    "data/network/lyrics/LyricsfileParser.kt",
    "data/navidrome/model/NavidromeAlbum.kt",
    "data/navidrome/model/NavidromeArtist.kt",
    "data/navidrome/model/NavidromeAuthMethod.kt",
    "data/navidrome/model/NavidromeMusicFolder.kt",
    "data/navidrome/model/NavidromePlaylist.kt",
    "data/navidrome/model/NavidromeSong.kt",
    "data/navidrome/model/NavidromeSongExtras.kt",
    "data/network/jellyfin/JellyfinResponseParser.kt",
    "data/network/navidrome/NavidromeResponseParser.kt",
    "data/network/navidrome/ServerCapabilities.kt",
    "data/network/navidrome/SubsonicErrors.kt",
    "data/network/navidrome/SubsonicModels.kt",
    "data/playlist/PlaylistFiles.kt",
    "data/repository/ServerLyricsMapper.kt",
    "presentation/utils/DecorativeFrames.kt",
    "utils/EmbeddedLyricsInspector.kt",
    "utils/Extensions.kt",
    "utils/GenreParser.kt",
    "utils/LegacyTextDecoder.kt",
    "utils/LyricsUtils.kt",
    "utils/TextFolding.kt",
    "utils/TtmlLyricsParser.kt",
)

// -Pperf builds the harness in perf/ instead of the app: the same code and pipeline, without a window.
val isPerf = providers.gradleProperty("perf").isPresent
if (isPerf) {
    layout.buildDirectory = file("build-perf")
    // It drives the same internal classes of Nucleus that a window does.
    tasks.named<KotlinJvmCompile>("compileKotlin") {
        friendPaths.from(configurations.compileClasspath.map { jars -> jars.filter { it.name.startsWith("nucleus.window-runtime") || it.name.startsWith("nucleus.nucleus-application") } })
    }
    tasks.register("perfClasspath") {
        val jars = sourceSets.main.get().runtimeClasspath
        val list = layout.buildDirectory.file("classpath.txt")
        inputs.files(jars)
        outputs.file(list)
        doLast { list.get().asFile.writeText(jars.asPath) }
    }
}

kotlin {
    jvmToolchain(25)
    sourceSets.main {
        if (isPerf) kotlin.srcDir("perf/kotlin")
        kotlin.srcDir("../app/src/main/java")
        kotlin.include("com/pixel/player/desktop/**")
        kotlin.include(sharedSources.map { "com/pixel/player/$it" })
    }
}

val sqliteVersion = "2.7.1"
val sqliteJar = configurations.create("sqliteJar") { isTransitive = false }

dependencies {
    sqliteJar("androidx.sqlite:sqlite-bundled-jvm:$sqliteVersion")
    implementation("org.jetbrains.compose.ui:ui:$composeVersion")
    implementation("org.jetbrains.compose.foundation:foundation:$composeVersion")
    implementation("org.jetbrains.compose.material3:material3:$composeVersion")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.sqlite:sqlite-bundled:$sqliteVersion")
    implementation("com.materialkolor:material-color-utilities:6.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // What the shared parsers of server answers read. Android has it built in.
    implementation("org.json:json:20261213")
    implementation("dev.nucleusframework:nucleus.nucleus-application:$nucleusVersion")
    implementation("dev.nucleusframework:nucleus.fs-watcher:$nucleusVersion")
    implementation("dev.nucleusframework:nucleus.menu-macos:$nucleusVersion")
    implementation("dev.nucleusframework:nucleus.launcher-macos:$nucleusVersion")
    implementation("dev.nucleusframework:nucleus.launcher-windows:$nucleusVersion")
    implementation("dev.nucleusframework:nucleus.media-control:$nucleusVersion")
    if (isPerf) implementation("dev.nucleusframework:nucleus.graalvm-runtime:$nucleusVersion")

    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:6.1.3")
    testImplementation("com.google.truth:truth:1.4.5")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}

// Opens the window with sample songs and without sound.
tasks.register<JavaExec>("runSample") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.pixel.player.desktop.preview.SampleAppKt"
    if (isMac) jvmArgs("-XstartOnFirstThread")
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}

// Scrolls 5,000 sample songs without a window and prints what a frame costs.
tasks.register<JavaExec>("scrollBenchmark") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.pixel.player.desktop.preview.ScrollBenchmarkKt"
    jvmArgs("-Djava.awt.headless=true", "--enable-native-access=ALL-UNNAMED")
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}

// FFmpeg, miniaudio and the engine in one library. The script skips what is up to date, so a change
// in native/src takes seconds.
val buildNative = tasks.register<Exec>("buildNative") {
    description = "Builds ${host.engine}."
    inputs.files("native/build.sh").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("native/src").withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file("native/build/lib/${host.engine}")
    if (isWindows) {
        // By its path: Windows would take the bash of its Linux subsystem first, wherever that is in PATH.
        val bash = System.getenv("PATH").split(';').map { File(it, "bash.exe") }
            .firstOrNull { it.isFile && !it.path.contains("system32", ignoreCase = true) && !it.path.contains("WindowsApps", ignoreCase = true) }
        commandLine(bash?.path ?: "C:/Program Files/Git/bin/bash.exe", "native/build.sh")
    } else {
        commandLine("native/build.sh")
    }
}

// Nucleus finds the libraries here. Listed in META-INF/nucleus/native-libraries, they ship next to
// the executable of the app instead of in a jar. SQLite would otherwise carry the ones of all systems
// inside the executable and write its own to a temporary file at each start.
tasks.processResources {
    val folder = host.nucleus
    into("nucleus/native/$folder") {
        from(buildNative)
        from({ sqliteJar.map(::zipTree) }) {
            include("natives/${host.sqlite}/${host.sqliteLibrary}")
            eachFile { relativePath = RelativePath(true, "nucleus", "native", folder, name) }
            includeEmptyDirs = false
        }
    }
}

tasks.test {
    useJUnitPlatform()
    // Headless, or the first class of AWT puts the icon of Java into the Dock.
    jvmArgs("-Djava.awt.headless=true", "--enable-native-access=ALL-UNNAMED")
    environment("PIXELPLAYER_AUDIO", "null")
    // The log of a CI machine is all there is when it goes away.
    testLogging { exceptionFormat = TestExceptionFormat.FULL }
}

// Scans a folder into a temporary index and prints timings: -Pmusic=/path/to/music [-Psamples=/folder/for/scaled/covers]
tasks.register<JavaExec>("libraryTool") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.pixel.player.desktop.library.LibraryToolKt"
    args(listOf("music", "samples").mapNotNull { providers.gradleProperty(it).orNull })
}

// The font and the licence texts of the Android app, read from where they are.
tasks.processResources {
    from("../app/src/main/res/font/gflex_variable.ttf") { into("font") }
    from("../app/src/main/assets/licenses/texts") {
        into("licenses")
        exclude("CC0-1.0.txt")
    }
}

// Renders screens with sample data to PNG, without a window: ./gradlew preview --args="build/preview songs"
tasks.register<JavaExec>("preview") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.pixel.player.desktop.preview.PreviewKt"
    jvmArgs("-Djava.awt.headless=true", "--enable-native-access=ALL-UNNAMED")
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}

// All the sizes that macOS draws the icon in, from the one picture of 1024 pixels.
val appIcon = tasks.register<Exec>("appIcon") {
    description = "Makes the .icns of the app."
    val source = layout.projectDirectory.file("src/main/icon/icon.png").asFile
    val iconset = temporaryDir.resolve("PixelPlayer.iconset")
    val icon = layout.buildDirectory.file("icon/PixelPlayer.icns").get().asFile
    inputs.file(source).withPathSensitivity(PathSensitivity.NONE)
    outputs.file(icon)
    val sizes = listOf(16, 32, 128, 256, 512).joinToString("\n") { side ->
        "sips -z $side $side \"$1\" --out \"$2/icon_${side}x$side.png\"\n" +
            "sips -z ${side * 2} ${side * 2} \"$1\" --out \"$2/icon_${side}x$side@2x.png\""
    }
    val script = "set -e\nrm -rf \"$2\"\nmkdir -p \"$2\" \"$(dirname \"$3\")\"\n{\n$sizes\n} >/dev/null\niconutil -c icns -o \"$3\" \"$2\""
    commandLine("/bin/bash", "-c", script, "appIcon", source.path, iconset.path, icon.path)
}

// Writes src/main/icon/icon-windows.ico anew. It is checked in, because it changes only with the picture.
tasks.register<JavaExec>("windowsIcon") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.pixel.player.desktop.preview.WindowsIconKt"
    args("src/main/icon/icon-windows.svg", "src/main/icon/icon-windows.ico")
    jvmArgs("-Djava.awt.headless=true", "--enable-native-access=ALL-UNNAMED")
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}

// The packaged apps have it in their bundle. From here the process sets it itself.
if (isMac) tasks.withType<JavaExec>().named { it == "run" }.configureEach {
    dependsOn(appIcon)
    environment("PIXELPLAYER_ICON", layout.buildDirectory.file("icon/PixelPlayer.icns").get().asFile.path)
}

/** Why macOS asks for the local network, in every language of the app. With these macOS also uses them for its dialogs. */
val localNetworkUse = mapOf(
    "en" to "PixelPlayer plays from music servers in your network.",
    "ar" to "يشغّل PixelPlayer الموسيقى من خوادم الموسيقى في شبكتك.",
    "cs" to "PixelPlayer přehrává z hudebních serverů ve vaší síti.",
    "de" to "PixelPlayer spielt Musik von Musikservern in deinem Netzwerk.",
    "es" to "PixelPlayer reproduce desde servidores de música de tu red.",
    "fr" to "PixelPlayer lit la musique des serveurs musicaux de votre réseau.",
    "id" to "PixelPlayer memutar dari server musik di jaringan Anda.",
    "it" to "PixelPlayer riproduce dai server musicali nella tua rete.",
    "ko" to "PixelPlayer는 네트워크에 있는 음악 서버에서 재생합니다.",
    "nb" to "PixelPlayer spiller fra musikkservere i nettverket ditt.",
    "pt-BR" to "O PixelPlayer reproduz de servidores de música na sua rede.",
    "ru" to "PixelPlayer воспроизводит музыку с серверов в вашей сети.",
    "sk" to "PixelPlayer prehráva z hudobných serverov vo vašej sieti.",
    "tr" to "PixelPlayer, ağınızdaki müzik sunucularından çalar.",
    "vi" to "PixelPlayer phát nhạc từ các máy chủ nhạc trong mạng của bạn.",
    "zh-Hans" to "PixelPlayer 可播放你网络中音乐服务器上的音乐。",
)

val packageFormat = if (isMac) TargetFormat.Dmg else if (isWindows) TargetFormat.Nsis else TargetFormat.AppImage

nucleus.application {
    mainClass = if (isPerf) "com.pixel.player.desktop.perf.PerfKt" else "com.pixel.player.desktop.MainKt"
    nucleusOptimization {
        partialRedraw = true
        // glibc would give every thread of a scan a heap of its own, and keep them.
        mallocArenas = true
    }
    nativeDistributions {
        targetFormats(packageFormat)
        packageName = "PixelPlayer"
        packageVersion = "1.0.0"
        description = "Plays your music"
        vendor = "PixelPlayer"
        homepage = "https://github.com/PixelPlayerHQ/PixelPlayer"
        macOS {
            bundleID = "com.pixel.player.desktop"
            appCategory = "public.app-category.music"
            iconFile.fileProvider(appIcon.map { it.outputs.files.singleFile })
            // Without it macOS keeps up to 200 MB of freed covers for the next ones.
            infoPlist {
                localNetworkUse.forEach { (language, text) -> localization(language, mapOf("NSLocalNetworkUsageDescription" to text)) }
                extraKeysRawXml = "<key>LSEnvironment</key><dict><key>MallocSpaceEfficient</key><string>1</string></dict>" +
                    // Music servers at home often have no certificate, and macOS asks once before it lets an app reach them.
                    "<key>NSAppTransportSecurity</key><dict><key>NSAllowsArbitraryLoads</key><true/></dict>" +
                    "<key>NSLocalNetworkUsageDescription</key><string>${localNetworkUse["en"]}</string>"
            }
        }
        windows {
            iconFile = file("src/main/icon/icon-windows.ico")
            nsis {
                // For one person, so it asks for no administrator.
                oneClick = false
                perMachine = false
                allowToChangeInstallationDirectory = true
                createDesktopShortcut = false
                multiLanguageInstaller = true
            }
        }
        linux {
            iconFile = file("src/main/icon/icon-linux.png")
            appCategory = "AudioVideo;Audio;Player"
            appImage {
                genericName = "Music player"
            }
        }
    }
    graalvm {
        isEnabled = true
        imageName = "PixelPlayer"
        // Three quarters of the size, and not slower: the work is in Skia.
        optimization = NativeImageOptimization.SIZE
        buildArgs.add("-H:ExcludeResources=natives/.*")
        // By default it grows to a tenth of a quarter of the memory of the Mac, with 2 MB in use.
        buildArgs.add("-R:MaxNewSize=${8 shl 20}")
        // With -Psymbols the functions have names in Instruments and sample.
        if (providers.gradleProperty("symbols").isPresent) buildArgs.addAll("-H:+UnlockExperimentalVMOptions", "-H:-DeleteLocalSymbols")
    }
}

if (providers.gradleProperty("symbols").isPresent) {
    tasks.named { it.startsWith("strip") && "Graalvm" in it }.configureEach { enabled = false }
}

// Nucleus stops at the folder of the app here.
tasks.named { it == "packageGraalvmNativeDistributionForCurrentOS" }.configureEach { dependsOn("packageGraalvm${packageFormat.name}") }

// For people who install nothing: the folder of the app, as it is. The marker tells Nucleus what it runs as.
if (isWindows) {
    val portableZip = tasks.register<Zip>("packagePortableZip") {
        val marker = temporaryDir.resolve(".nucleus-executable-type")
        doFirst { marker.writeText("zip") }
        dependsOn("createGraalvmNativeDistributable")
        from(layout.buildDirectory.dir("compose/binaries/main/graalvm-app"))
        from(temporaryDir) { into("PixelPlayer") }
        archiveFileName = "PixelPlayer-1.0.0-windows-x64-portable.zip"
        destinationDirectory = layout.buildDirectory.dir("compose/binaries/main/graalvm-zip")
    }
    tasks.named { it == "packageGraalvmNativeDistributionForCurrentOS" }.configureEach { dependsOn(portableZip) }
}

// Nucleus ships the whole libjvm of the JDK (15 MB) for AWT. native-image makes one of 60 KB for it.
tasks.withType<Copy>().named { it in setOf("copyGraalvmAwtDylibs", "copyGraalvmJvmSo", "copyGraalvmJvmDll") }.configureEach {
    val jvm = System.mapLibraryName("jvm")
    eachFile { if (name == jvm && file.parentFile.name == "server") exclude() }
    from(layout.buildDirectory.file("compose/tmp/main/graalvm/nativeCompile/$jvm"))
}
