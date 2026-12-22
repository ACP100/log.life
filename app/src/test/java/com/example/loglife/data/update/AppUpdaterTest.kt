package com.example.loglife.data.update

import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppUpdaterTest {

    @Test
    fun `compares semantic versions accurately including multi-digit parts`() {
        assertThat(AppUpdater.isNewerVersion("1.6.0", "v1.6.1")).isTrue()
        assertThat(AppUpdater.isNewerVersion("1.6.9", "v1.10.0")).isTrue()
        assertThat(AppUpdater.isNewerVersion("1.6.1", "v1.6.1")).isFalse()
        assertThat(AppUpdater.isNewerVersion("1.7.0", "v1.6.9")).isFalse()
        assertThat(AppUpdater.isNewerVersion("1.6.0-debug", "v1.6.1")).isTrue()
    }

    @Test
    fun `parses GitHub latest release JSON and extracts APK asset URL`() {
        val sample = """
            {
              "tag_name": "v1.6.1",
              "html_url": "https://github.com/ACP100/log.life/releases/tag/v1.6.1",
              "body": "Added built-in updater and 4-column tile grid.",
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://example.com/checksums.txt"
                },
                {
                  "name": "log.life-v1.6.1.apk",
                  "browser_download_url": "https://github.com/ACP100/log.life/releases/download/v1.6.1/log.life-v1.6.1.apk"
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdater.parseLatestRelease(sample)
        assertThat(release).isNotNull()
        assertThat(release!!.tagName).isEqualTo("v1.6.1")
        assertThat(release.versionName).isEqualTo("1.6.1")
        assertThat(release.apkUrl).endsWith("log.life-v1.6.1.apk")
        assertThat(release.releaseNotes).contains("built-in updater")
    }
}
