package com.andrerinas.openheadunit.tabruta

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class AndroidAutoReleasesTest {
    private val index = AndroidAutoReleases.INDEX
    private fun item(major: Int, minor: Int, extra: String = "", origin: String = index) =
        """<a href="${origin}android-auto-$major-$minor-6650-release/">Android Auto $major.$minor.6650$extra</a>"""
    private fun row(major: Int, minor: Int, sdk: String, id: Int = 1, arch: String = "arm64-v8a") =
        """<div class="row table-row"><a href="/apk/google-inc/android-auto/android-auto-$major-$minor-6650-release/android-auto-$major-$minor-665024-release-$id-android-apk-download/">Android Auto</a>
            $arch <span>Android $sdk+</span> 120-640dpi</div>"""

    @Test fun prefersHighestStableNotMostRecentlyReuploadedOrBeta() {
        val listing = item(18, 7) + item(18, 10) + item(18, 10) + item(19, 0, " beta") +
            item(20, 1, origin = "https://other.example/") + item(22, 3).replace("22.3.", "22.4.")
        assertEquals(listOf(10, 7), AndroidAutoReleases.releases(listing).map { it.minor })
    }

    @Test fun choosesTabletCompatibleVariantAndSkipsUnrelatedRows() {
        val listing = item(18, 3)
        val page = row(18, 4, "16") + row(18, 3, "16", 4, "x86_64") +
            row(18, 3, "12L", 2) + row(18, 3, "10", 3)
        fun latest(sdk: Int) = AndroidAutoReleases.latest(sdk, 320) { if (it == index) listing else page }
        assertTrue(latest(29).endsWith("release-3-android-apk-download/"))
        assertTrue(latest(36).endsWith("release-2-android-apk-download/"))
        assertEquals(index, latest(28))
    }

    @Test fun triesEarlierBuildOnlyWhenNewerIsIncompatible() {
        val result = AndroidAutoReleases.latest(29, 280) {
            when {
                it == index -> item(19, 2) + item(18, 3)
                it.contains("19-2") -> row(19, 2, "13")
                else -> row(18, 3, "10")
            }
        }
        assertTrue(result.startsWith(index + "android-auto-18-3-6650-release/"))
    }

    @Test fun fallBackToVerifiedListingOrReleaseIfFormatChanges() {
        assertEquals(index, AndroidAutoReleases.latest(29, 320) { "new site" })
        val link = index + "android-auto-18-3-6650-release/"
        assertEquals(link, AndroidAutoReleases.latest(29, 320) { if (it == index) item(18, 3) else "new page" })
        assertEquals(link, AndroidAutoReleases.latest(29, 320) { if (it == index) item(18, 3) else throw IOException() })
    }

    @Test fun resolvesOriginalPagesForBothTablets() {
        val dir = System.getenv("TABRUTA_AA_TEST_DIR")
        assumeTrue("Local release pages", !dir.isNullOrBlank())
        for ((sdk, dpi, id) in listOf(Triple(29, 280, 3), Triple(36, 320, 2))) {
            val result = AndroidAutoReleases.latest(sdk, dpi) { url ->
                if (url == index) File(dir, "live-index.html").readText() else {
                    assertEquals(index + "android-auto-18-3-6650-release/", url)
                    File(dir, "r183.html").readText()
                }
            }
            assertEquals(index + "android-auto-18-3-6650-release/android-auto-18-3-665024-release-$id-android-apk-download/", result)
        }
    }
}
