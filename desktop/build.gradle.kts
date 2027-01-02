import dev.nucleusframework.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.compose") version "2.5.0"
    kotlin("plugin.serialization") version "2.5.0"
    id("org.jetbrains.compose") version "1.13.0"
    id("dev.nucleusframework") version "3.0.9"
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
    "data/media/ReplayGainTags.kt",
    "data/model/Lyrics.kt",
    "presentation/utils/DecorativeFrames.kt",
    "utils/EmbeddedLyricsInspector.kt",
    "utils/Extensions.kt",
    "utils/GenreParser.kt",
    "utils/LegacyTextDecoder.kt",
    "utils/LyricsUtils.kt",
    "utils/TextFolding.kt",
    "utils/TtmlLyricsParser.kt",
)

kotlin {
    jvmToolchain(25)
    sourceSets.main {
        kotlin.srcDir("../app/src/main/java")
        kotlin.include("com/pixel/player/desktop/**")
        kotlin.include(sharedSources.map { "com/pixel/player/$it" })
    }
}

dependencies {
    implementation("org.jetbrains.compose.ui:ui:$composeVersion")
    implementation("org.jetbrains.compose.foundation:foundation:$composeVersion")
    implementation("org.jetbrains.compose.material3:material3:$composeVersion")
    implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.sqlite:sqlite-bundled:2.7.1")
    implementation("com.materialkolor:material-color-utilities:6.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("dev.nucleusframework:nucleus.nucleus-application:$nucleusVersion")
    implementation("dev.nucleusframework:nucleus.fs-watcher:$nucleusVersion")
    implementation("dev.nucleusframework:nucleus.menu-macos:$nucleusVersion")
    implementation("dev.nucleusframework:nucleus.media-control:$nucleusVersion")
    implementation("io.github.vinceglb:filekit-dialogs:0.17.1")

    testImplementation("org.junit.jupiter:junit-jupiter:6.1.3")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher:6.1.3")
    testImplementation("com.google.truth:truth:1.4.5")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}

// Opens the window with sample songs and without sound.
tasks.register<JavaExec>("runSample") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.pixel.player.desktop.preview.SampleAppKt"
    jvmArgs("-XstartOnFirstThread", "--enable-native-access=ALL-UNNAMED")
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
    description = "Builds libpixelplayer_engine.dylib."
    inputs.files("native/build.sh").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir("native/src").withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file("native/build/lib/libpixelplayer_engine.dylib")
    commandLine("native/build.sh")
}

// Nucleus finds the library here. Listed in META-INF/nucleus/native-libraries, it ships next to the
// executable of the app instead of in a jar.
tasks.processResources {
    from(buildNative) { into("nucleus/native/darwin-aarch64") }
}

tasks.test {
    useJUnitPlatform()
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    environment("PIXELPLAYER_AUDIO", "null")
}

// Scans a folder into a temporary index and prints timings: -Pmusic=/path/to/music [-Psamples=/folder/for/scaled/covers]
tasks.register<JavaExec>("libraryTool") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.pixel.player.desktop.library.LibraryToolKt"
    args(listOf("music", "samples").mapNotNull { providers.gradleProperty(it).orNull })
}

// The fonts of the Android app, read from where they are.
tasks.processResources {
    from("../app/src/main/res/font") { into("font") }
}

// Renders screens with sample data to PNG, without a window: ./gradlew preview --args="build/preview songs"
tasks.register<JavaExec>("preview") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass = "com.pixel.player.desktop.preview.PreviewKt"
    jvmArgs("-Djava.awt.headless=true", "--enable-native-access=ALL-UNNAMED")
    javaLauncher = javaToolchains.launcherFor(java.toolchain)
}

nucleus.application {
    mainClass = "com.pixel.player.desktop.MainKt"
    nucleusOptimization { partialRedraw = true }
    nativeDistributions {
        targetFormats(TargetFormat.Dmg)
        packageName = "PixelPlayer"
        packageVersion = "1.0.0"
        macOS {
            bundleID = "com.pixel.player.desktop"
            appCategory = "public.app-category.music"
        }
    }
    graalvm {
        isEnabled = true
        imageName = "PixelPlayer"
    }
}
