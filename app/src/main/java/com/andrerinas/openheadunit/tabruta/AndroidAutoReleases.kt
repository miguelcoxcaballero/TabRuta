package com.andrerinas.openheadunit.tabruta

import java.io.ByteArrayOutputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.math.abs

/** User-initiated selection of a web page. No third-party content runs inside TabRuta. */
internal object AndroidAutoReleases {
    private const val ORIGIN = "https://www.apkmirror.com"
    private const val PREFIX = "/apk/google-inc/android-auto/"
    const val INDEX = ORIGIN + PREFIX
    private const val MAX_PAGE = 2_500_000

    // The release slug also ends in "-release" for betas. Match the full visible stable
    // title as well. Upload order is not version order, especially for older tablet builds.
    private val stable = Regex(
        """href\s*=\s*["'](?:https://www[.]apkmirror[.]com)?/apk/google-inc/android-auto/(android-auto-(\d{1,3})-(\d{1,2})-(\d{3,9})-release)/["'][^>]{0,512}>\s*Android Auto\s+(\d+)[.](\d+)[.](\d+)\s*</a>""",
        RegexOption.IGNORE_CASE)
    private val download = Regex(
        """href\s*=\s*["'](?:https://www[.]apkmirror[.]com)?(/apk/google-inc/android-auto/android-auto-\d{1,3}-\d{1,2}-\d{3,9}-release/android-auto-\d{1,3}-\d{1,2}-(\d{4,9})-release(?:-\d+)?-android-apk-download/)["']""",
        RegexOption.IGNORE_CASE)
    private val separator = Regex("""<div\b[^>]{0,300}class\s*=\s*["'][^"']{0,250}\btable-row\b[^"']{0,250}["'][^>]{0,250}>""", RegexOption.IGNORE_CASE)
    private val tag = Regex("<[^>]{0,4096}>")
    private val android = Regex("""Android\s+(\d{1,2})(?:[.](\d{1,2}))?(L)?\s*[+]""", RegexOption.IGNORE_CASE)
    private val dpi = Regex("""\b(\d{2,4})(?:\s*[-–]\s*(\d{2,4}))?\s*dpi""", RegexOption.IGNORE_CASE)

    data class Version(val slug: String, val major: Int, val minor: Int, val build: Int) {
        val page get() = INDEX + slug + "/"
    }
    data class Variant(val page: String, val minSdk: Int, val distance: Int, val build: Int)

    fun releases(html: String) = stable.findAll(html).mapNotNull { m ->
        val g = m.groupValues
        if (g[2] != g[5] || g[3] != g[6] || g[4] != g[7]) return@mapNotNull null
        Version(g[1], g[2].toInt(), g[3].toInt(), g[4].toInt())
    }.distinct().sortedWith(compareByDescending<Version> { it.major }.thenByDescending { it.minor }
        .thenByDescending { it.build }).toList()

    private fun minSdk(text: String): Int? {
        val values = android.find(text)?.groupValues ?: return null
        return when (val major = values[1].toInt()) {
            8 -> if (values[2] == "1") 27 else 26
            9 -> 28
            10 -> 29
            11 -> 30
            12 -> if (values[3].isNotBlank() || values[2] == "1") 32 else 31
            in 13..16 -> major + 20
            else -> null
        }
    }

    fun variant(html: String, release: Version, sdk: Int, density: Int): Variant? {
        val candidates = mutableListOf<Variant>()
        val prefix = PREFIX + release.slug + "/android-auto-" + release.major + "-" + release.minor + "-"
        for (source in html.split(separator).drop(1)) {
            val row = source.take(12000)
            val match = download.find(row) ?: continue
            val path = match.groupValues[1]
            if (!path.startsWith(prefix)) continue
            val text = row.replace(tag, " ").replace("&nbsp;", " ").replace("&#8211;", "-")
            if (!text.contains("arm64-v8a", true) && !text.contains("universal", true)) continue
            val api = minSdk(text) ?: continue
            if (api > sdk) continue
            val screen = dpi.find(text)?.groupValues
            val distance = if (screen == null) {
                if (text.contains("nodpi", true)) 0 else 1000
            } else {
                val low = screen[1].toInt()
                val high = screen[2].toIntOrNull() ?: low
                if (low > high) continue
                abs(density - density.coerceIn(low, high))
            }
            candidates.add(Variant(ORIGIN + path, api, distance, match.groupValues[2].toInt()))
        }
        return candidates.minWithOrNull(compareBy<Variant> { it.distance }
            .thenByDescending { it.build }.thenByDescending { it.minSdk })
    }

    fun latest(sdk: Int, density: Int, fetch: (String) -> String = ::get): String {
        val versions = releases(fetch(INDEX))
        for (version in versions.take(3)) {
            val html = try { fetch(version.page) } catch (_: java.io.IOException) { return version.page }
            if (!download.containsMatchIn(html) || !separator.containsMatchIn(html)) return version.page
            val candidate = variant(html, version, sdk, density)
            if (candidate != null) return candidate.page
        }
        return INDEX
    }

    private fun get(address: String): String {
        require(address.startsWith(INDEX))
        val connection = URL(address).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 3500
            connection.readTimeout = 4500
            connection.setRequestProperty("Accept", "text/html")
            connection.setRequestProperty("Accept-Language", "en-US,en;q=0.8")
            connection.setRequestProperty("User-Agent", "TabRuta (Android Auto version lookup)")
            if (connection.responseCode != 200) throw java.io.IOException("Listing unavailable")
            val output = ByteArrayOutputStream()
            connection.inputStream.use { stream ->
                val buffer = ByteArray(16384)
                while (true) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    check(n > 0 && output.size() + n <= MAX_PAGE)
                    output.write(buffer, 0, n)
                }
            }
            return output.toString("UTF-8")
        } finally { connection.disconnect() }
    }
}
