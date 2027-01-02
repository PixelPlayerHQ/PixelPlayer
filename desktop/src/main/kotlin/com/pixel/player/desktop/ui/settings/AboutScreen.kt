package com.pixel.player.desktop.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.screens.LocalContentWidth
import dev.nucleusframework.core.runtime.NucleusApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** As in the build file. Null only in tests. */
internal val appVersion: String? get() = NucleusApp.version

/** The app, its licence and what it is made of. Each row opens the text of a licence. */
@Composable
fun AboutScreen(app: AppState) {
    val inset = pageInset()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = inset, end = inset, bottom = 22.dp)) {
        PageHeading(Strings.About)
        Column(Modifier.widthIn(max = PAGE_WIDTH), Arrangement.spacedBy(16.dp)) {
            SettingsGroup {
                SettingsRow(Strings.AppName, Strings.version(appVersion), glyph = Glyph.Logo, height = TALL_ROW)
                SettingsRow(License.Gpl3.title, Strings.LicenseDetail, onClick = { app.go(Screen.LicenseText(License.Gpl3, Strings.AppCopyright)) })
            }
            SettingsSection(Glyph.Info, Strings.ThirdParty, rows = {
                Components.forEach { part ->
                    SettingsRow(
                        part.name,
                        "${part.copyright} · ${part.license.title}",
                        onClick = { app.go(Screen.LicenseText(part.license, Strings.copyright(part.name, part.copyright))) },
                    )
                }
            })
        }
    }
}

/** The whole text of [license], below the copyright that it is about. */
@Composable
fun LicenseScreen(license: License, notice: String) {
    val inset = pageInset()
    val paragraphs by produceState(emptyList<String>(), license) { value = withContext(Dispatchers.IO) { license.paragraphs() } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = inset, end = inset, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { PageHeading(license.title, 26.sp) }
        item { Label(notice, Type.SettingsLabel, ColorRole.Ink, Modifier.widthIn(max = PAGE_WIDTH), maxLines = 4) }
        items(paragraphs) { Label(it, Type.Note, ColorRole.Text, Modifier.widthIn(max = PAGE_WIDTH), maxLines = Int.MAX_VALUE) }
    }
}

private val PAGE_WIDTH = 720.dp

@Composable
private fun pageInset(): Dp = (LocalContentWidth.current * 0.027f).coerceIn(18.dp, 40.dp)

/** The texts are those that the Android app ships, and the one that comes with the JDK. */
enum class License(val title: String, private val file: String) {
    Gpl3("GNU General Public License v3", "GPL-3.0"),
    Lgpl21("GNU Lesser General Public License v2.1", "LGPL-2.1"),
    Apache2("Apache License 2.0", "Apache-2.0"),
    Mit("MIT License", "MIT"),
    Bsd3("BSD 3-Clause License", "BSD-3-Clause"),
    Ofl("SIL Open Font License 1.1", "OFL-1.1"),
    Gpl2WithClasspath("GNU General Public License v2 with Classpath Exception", "GPL-2.0-with-classpath-exception");

    /** Lines that were broken for a terminal are put together again. */
    internal fun paragraphs(): List<String> {
        val text = checkNotNull(License::class.java.classLoader.getResourceAsStream("licenses/$file.txt")) { file }
            .use { it.readBytes().decodeToString() }
        return text.split(BlankLines).map { it.trim().replace(LineBreak, " ") }.filter { it.isNotEmpty() }
    }

    private companion object {
        val BlankLines = Regex("\\n\\s*\\n")
        val LineBreak = Regex("\\s*\\n\\s*")
    }
}

private class Part(val name: String, val copyright: String, val license: License)

/** What ends up in the app, be it linked or in the image. Public domain code has no licence to show. */
private val Components = listOf(
    Part("Kotlin, coroutines and serialization", "JetBrains s.r.o. and Kotlin contributors", License.Apache2),
    Part("Compose Multiplatform and Skiko", "JetBrains s.r.o.", License.Apache2),
    Part("Jetpack Compose, Lifecycle and SQLite", "The Android Open Source Project", License.Apache2),
    Part("Nucleus", "2026 Elie Gambache", License.Mit),
    Part("tao", "2020-2021 Tauri Programme within The Commons Conservancy", License.Apache2),
    Part("OpenJDK and GraalVM", "Oracle and its affiliates", License.Gpl2WithClasspath),
    Part("Material Color Utilities", "Google LLC and Jordon de Hoog", License.Apache2),
    Part("Skia", "2011 Google LLC", License.Bsd3),
    Part("FFmpeg", "The FFmpeg developers", License.Lgpl21),
    Part("miniaudio", "2026 David Reid", License.Mit),
    Part("bs2b crossfeed", "2005 Boris Mikhaylov", License.Mit),
    Part("Google Sans Flex", "2022 The Google Sans Flex Project Authors", License.Ofl),
)
