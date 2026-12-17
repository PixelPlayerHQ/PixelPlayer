package com.lostf1sh.pixelplayeross.data.update

import com.google.common.truth.Truth.assertThat
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test

class GitHubReleaseTest {
    private val abis = listOf("arm64-v8a", "armeabi-v7a")

    private fun release(version: String, code: Int, suffix: String = ""): JSONObject {
        val assets = JSONArray()
        for (abi in abis.reversed()) {
            val name = "PixelPlayer-$version-$code$suffix-$abi.apk"
            assets.put(
                JSONObject()
                    .put("name", name)
                    .put("browser_download_url", "https://github.com/PixelPlayerHQ/PixelPlayer/releases/download/v$version/$name")
            )
        }
        return JSONObject()
            .put("tag_name", "v$version")
            .put("prerelease", '-' in version)
            .put("assets", assets)
    }

    @Test
    fun `stable requires a published matching APK and prefers the device ABI order`() {
        val stable = release("0.8.0", 100)
        val apk = AppReleaseSource.parseStable(stable, abis)!!
        assertThat(apk.apkUrl).endsWith("/PixelPlayer-0.8.0-100-arm64-v8a.apk")
        assertThat(apk.isNewerThan("0.8.0-alpha.9", 99)).isTrue()
        assertThat(apk.isNewerThan("0.8.1-alpha.1", 101)).isFalse()
        assertThat(AppReleaseSource.parseStable(stable, listOf("x86"))).isNull()
        assertThat(AppReleaseSource.parseStable(release("0.8.0", 100, "-full"), abis)).isNull()
        assertThat(AppReleaseSource.parseStable(stable.put("draft", true), abis)).isNull()
    }

    @Test
    fun `old releases and unrelated download URLs are ignored`() {
        assertThat(AppReleaseSource.parseStable(release("0.7.5-beta", 9).put("prerelease", false), abis)).isNull()
        val stable = release("0.8.0", 100)
        stable.getJSONArray("assets").getJSONObject(1).put("browser_download_url", "https://example.invalid/app.apk")
        assertThat(AppReleaseSource.parseStable(stable, listOf("arm64-v8a"))).isNull()
    }

    @Test
    fun `alpha stays on the installed distribution and cannot downgrade a newer stable`() {
        val releases = JSONArray()
            .put(release("0.8.0-alpha.12", 112, "-full"))
            .put(release("0.8.0-alpha.10", 110))
            .put(release("0.8.0-alpha.9", 109))
            .put(release("0.8.0", 113))
        val apk = AppReleaseSource.parseLatestAlpha(releases, abis)!!
        assertThat(apk.versionName).isEqualTo("0.8.0-alpha.10")
        assertThat(apk.isNewerThan("0.8.0", 113)).isFalse()
    }
}
