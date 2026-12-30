package com.andrerinas.openheadunit.tabruta

import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile

/** Only the document the user picked. The app never executes or follows links inside an archive. */
internal object AndroidAutoBundle {
    private const val GOOGLE = "1ca8dcc0bed3cbd872d2cb791200c0292ca9975768a82d676b8b424fb65b5295"
    private const val GEARHEAD = "fdb00c43dbde8b51cb312aa81d3b5fa17713adb94b28f598d77f8eb89daceedf"
    const val DOCUMENT_LIMIT = 128L * 1024 * 1024
    private const val CONTENT_LIMIT = 216L * 1024 * 1024
    private val configName = Regex("split_config[.]([a-zA-Z0-9_-]{1,48})[.]apk")
    private val densities = mapOf("ldpi" to 120, "mdpi" to 160, "tvdpi" to 213, "hdpi" to 240,
        "xhdpi" to 320, "xxhdpi" to 480, "xxxhdpi" to 640)
    private val abis = setOf("arm64_v8a", "armeabi_v7a", "x86", "x86_64", "riscv64")

    fun isGoogleSigner(cert: ByteArray): Boolean {
        val fingerprint = MessageDigest.getInstance("SHA-256").digest(cert)
            .joinToString("") { "%02x".format(Locale.ROOT, it) }
        return fingerprint == GOOGLE || fingerprint == GEARHEAD
    }

    class WrongFile : Exception()
    class WrongAbi : Exception()
    class OldVersion : Exception()
    class UnsupportedSdk : Exception()
    data class Payload(val base: File, val splits: List<File>) {
        val files get() = listOf(base) + splits
    }

    private fun copy(src: InputStream, dst: File, limit: Long): Long {
        val chunk = ByteArray(65536)
        var count = 0L
        dst.outputStream().use { out ->
            while (true) {
                val n = src.read(chunk)
                if (n == -1) break
                if (n <= 0 || n > limit - count) throw WrongFile()
                out.write(chunk, 0, n)
                count += n
            }
        }
        if (count == 0L) throw WrongFile()
        return count
    }

    /** Only known, flat APK names are materialized. Never extract metadata or an arbitrary path. */
    private fun select(zip: ZipFile, density: Int): List<ZipEntry> {
        val names = HashSet<String>()
        val languages = mutableListOf<ZipEntry>()
        val displays = mutableListOf<Pair<Int, ZipEntry>>()
        var arm: ZipEntry? = null
        var hasAbi = false
        var base: ZipEntry? = null
        for (entry in zip.entries().asSequence()) {
            val name = entry.name
            if (names.size >= 384 || !names.add(name) || name.length > 200) throw WrongFile()
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            if (entry.size !in 1L..CONTENT_LIMIT) throw WrongFile()
            if (name == "base.apk") { base = entry; continue }
            val config = configName.matchEntire(name)?.groupValues?.get(1) ?: throw WrongFile()
            when {
                config in densities -> displays.add(densities.getValue(config) to entry)
                config in abis -> {
                    hasAbi = true
                    if (config == "arm64_v8a") arm = entry
                }
                else -> languages.add(entry)
            }
        }
        if (hasAbi && arm == null) throw WrongAbi()
        val display = displays.minByOrNull { kotlin.math.abs(it.first - density.coerceIn(1, 1000)) }
        val files = listOfNotNull(base ?: throw WrongFile(), arm, display?.second) + languages
        if (files.size !in 1..150 || files.sumOf { it.size } > CONTENT_LIMIT) throw WrongFile()
        return files
    }

    /**
     * Parse a bounded private copy. AndroidAutoPackage verifies the Google signature, identity,
     * SDK and increasing version before the installer receives a byte. Android verifies matching
     * signatures, package ID and version of all selected splits in the same full install session.
     */
    fun <T> use(source: InputStream, cache: File, density: Int, block: (Payload) -> T): T {
        val dir = Files.createTempDirectory(cache.toPath(), "aa-").toFile()
        try {
            val file = File(dir, "document.apk")
            copy(source, file, DOCUMENT_LIMIT)
            val payload = ZipFile(file).use { zip ->
                if (zip.getEntry("AndroidManifest.xml") != null) {
                    if (zip.getEntry("base.apk") != null) throw WrongFile()
                    var hasLibraries = false
                    var arm64 = false
                    for (entry in zip.entries().asSequence()) {
                        if (!entry.name.startsWith("lib/") || !entry.name.endsWith(".so")) continue
                        hasLibraries = true
                        if (entry.name.startsWith("lib/arm64-v8a/")) arm64 = true
                    }
                    if (hasLibraries && !arm64) throw WrongAbi()
                    Payload(file, emptyList())
                } else {
                    val files = select(zip, density).map { entry ->
                        val out = File(dir, entry.name)
                        if (zip.getInputStream(entry).use { copy(it, out, entry.size) } != entry.size)
                            throw WrongFile()
                        out
                    }
                    Payload(files.first(), files.drop(1))
                }
            }
            return block(payload)
        } catch (_: ZipException) {
            throw WrongFile()
        } finally { dir.deleteRecursively() }
    }
}
