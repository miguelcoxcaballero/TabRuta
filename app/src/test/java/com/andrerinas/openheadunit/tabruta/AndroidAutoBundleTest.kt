package com.andrerinas.openheadunit.tabruta

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class AndroidAutoBundleTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun shortFileOrWrongSignerCannotBePassedToTheInstaller() {
        assertFalse(AndroidAutoBundle.isGoogleSigner(byteArrayOf(1, 2, 3)))
        val source = "not an Android Auto package".byteInputStream()
        assertThrows(AndroidAutoBundle.WrongFile::class.java) {
            AndroidAutoBundle.use(source, temp.root, 320) { fail("Unverified file reached installer") }
        }
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun rejectsInvalidArchiveAndStopsAtTheLimit() {
        for (size in listOf(128L, AndroidAutoBundle.DOCUMENT_LIMIT * 3)) {
            var count = 0L
            val stream = object : InputStream() {
                override fun read(): Int = error("Expected a buffered read")
                override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                    if (count == size) return -1
                    val n = minOf(size - count, len.toLong()).toInt()
                    count += n
                    return n
                }
            }
            assertThrows(AndroidAutoBundle.WrongFile::class.java) {
                AndroidAutoBundle.use(stream, temp.root, 420) { fail("Unexpected callback") }
            }
            assertTrue(count <= AndroidAutoBundle.DOCUMENT_LIMIT + 65536)
            assertTrue(temp.root.listFiles()!!.isEmpty())
        }
    }

    private fun archive(vararg names: String) = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { zip ->
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(123)
                zip.closeEntry()
            }
        }
    }.toByteArray().inputStream()

    @Test fun rejectsUnsafeNamesConfusingArchivesAndWrongArchitectures() {
        for (bad in listOf("../evil.apk", "other.apk", "nested/base.apk", "AndroidManifest.xml")) {
            assertThrows(AndroidAutoBundle.WrongFile::class.java) {
                AndroidAutoBundle.use(archive("base.apk", bad), temp.root, 320) { fail() }
            }
        }
        for (bad in listOf(archive("base.apk", "split_config.x86.apk"),
                archive("AndroidManifest.xml", "lib/x86/code.so"))) {
            assertThrows(AndroidAutoBundle.WrongAbi::class.java) {
                AndroidAutoBundle.use(bad, temp.root, 320) { fail() }
            }
        }
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun supportsStandaloneApkAndCleansUpWhenUserCancels() {
        val source = archive("AndroidManifest.xml", "lib/arm64-v8a/code.so")
        assertThrows(IllegalStateException::class.java) {
            AndroidAutoBundle.use(source, temp.root, 320) { payload ->
                assertTrue(payload.base.isFile)
                assertTrue(payload.splits.isEmpty())
                error("Cancelled")
            }
        }
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    @Test fun selectsJustOneMatchingAbiAndDensityAlongsideLanguages() {
        val source = archive("base.apk", "split_config.x86.apk", "split_config.arm64_v8a.apk",
            "split_config.es.apk", "split_config.hdpi.apk", "split_config.xxhdpi.apk", "info.json")
        AndroidAutoBundle.use(source, temp.root, 450) { payload ->
            assertEquals(listOf("base.apk", "split_config.arm64_v8a.apk", "split_config.xxhdpi.apk",
                "split_config.es.apk"), payload.files.map { it.name })
        }
        assertTrue(temp.root.listFiles()!!.isEmpty())
    }

    /** Optional local archives, deliberately excluded from both the repo and TabRuta. */
    @Test fun threeRealDeliveriesRetainTheOriginalApksForTheTablet() {
        val dir = System.getenv("TABRUTA_AA_TEST_DIR")
        assumeTrue("Local Android Auto packages", !dir.isNullOrBlank())
        for ((file, dpi, suffix) in listOf(Triple("android-auto", 280, "xhdpi"),
            Triple("candidate2", 320, "xhdpi"), Triple("candidate3", 280, "xxhdpi"))) {
            File(dir, "$file.apkm").inputStream().use { stream ->
                AndroidAutoBundle.use(stream, temp.root, dpi) { payload ->
                    val names = payload.files.map { it.name }
                    assertEquals(if (file == "candidate2") 28 else 27, names.distinct().size)
                    assertEquals("base.apk", payload.base.name)
                    assertTrue("split_config.arm64_v8a.apk" in names)
                    assertTrue("split_config.de.apk" in names)
                    assertTrue("split_config.es.apk" in names)
                    assertEquals(listOf("split_config.$suffix.apk"), names.filter { it.endsWith("hdpi.apk") })
                    assertTrue(payload.files.all { it.length() > 0 })
                }
            }
            assertTrue(temp.root.listFiles()!!.isEmpty())
        }
    }
}
