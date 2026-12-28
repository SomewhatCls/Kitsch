package de.nextinternet.kitsch.core.installer

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkArchiveExtractorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val extractor = ApkArchiveExtractor()

    @Test
    fun `keeps direct APK without unpacking`() = runTest {
        val downloaded = tempFolder.newFile("raw.download")
        writeZip(downloaded, mapOf("AndroidManifest.xml" to "manifest".toByteArray(), "classes.dex" to byteArrayOf(1, 2, 3)))
        val target = File(tempFolder.root, "final.apk")

        var unpackedCallbackCalled = false
        val result = extractor.prepareInstallableApk(downloaded, target) {
            unpackedCallbackCalled = true
        }

        assertTrue(result is ApkExtractionResult.Ready)
        val ready = result as ApkExtractionResult.Ready
        assertFalse(ready.wasUnpacked)
        assertFalse(unpackedCallbackCalled)
        assertEquals(target.absolutePath, ready.apkFile.absolutePath)
        assertTrue(target.exists())
    }

    @Test
    fun `extracts nested APK from ZIP and ignores macOS metadata`() = runTest {
        val innerApkBytes = buildZipBytes(mapOf("AndroidManifest.xml" to "inner-apk".toByteArray()))
        val downloaded = tempFolder.newFile("bundle.zip")
        writeZip(
            downloaded,
            mapOf(
                "__MACOSX/._game.apk" to "junk".toByteArray(),
                "MyGame/readme.txt" to "hello".toByteArray(),
                "MyGame/game-release.apk" to innerApkBytes
            )
        )
        val target = File(tempFolder.root, "extracted.apk")

        var unpackedCallbackCalled = false
        val result = extractor.prepareInstallableApk(downloaded, target) {
            unpackedCallbackCalled = true
        }

        assertTrue(result is ApkExtractionResult.Ready)
        val ready = result as ApkExtractionResult.Ready
        assertTrue(ready.wasUnpacked)
        assertTrue(unpackedCallbackCalled)
        assertTrue(target.exists())
        assertFalse(downloaded.exists())
        assertArrayEquals(innerApkBytes, target.readBytes())
    }

    @Test
    fun `fails cleanly when ZIP contains no APK`() = runTest {
        val downloaded = tempFolder.newFile("pc_build.zip")
        writeZip(downloaded, mapOf("game.exe" to byteArrayOf(1, 2, 3), "readme.txt" to "hi".toByteArray()))
        val target = File(tempFolder.root, "out.apk")

        val result = extractor.prepareInstallableApk(downloaded, target)

        assertTrue(result is ApkExtractionResult.Failure)
        assertFalse(downloaded.exists())
        assertFalse(target.exists())
    }

    @Test
    fun `fails cleanly for unsupported RAR archive`() = runTest {
        val downloaded = tempFolder.newFile("game.rar")
        downloaded.writeBytes(byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x00))
        val target = File(tempFolder.root, "out.apk")

        val result = extractor.prepareInstallableApk(downloaded, target)

        assertTrue(result is ApkExtractionResult.Failure)
        assertTrue((result as ApkExtractionResult.Failure).message.contains("RAR"))
        assertFalse(downloaded.exists())
    }

    @Test
    fun `rejects corrupt nested APK inside ZIP and cleans up temp unpacking file`() = runTest {
        val downloaded = tempFolder.newFile("corrupt_bundle.zip")
        writeZip(
            downloaded,
            mapOf("game.apk" to "not-a-valid-zip-apk".toByteArray())
        )
        val target = File(tempFolder.root, "out.apk")

        val result = extractor.prepareInstallableApk(downloaded, target)

        assertTrue(result is ApkExtractionResult.Failure)
        assertFalse(downloaded.exists())
        assertFalse(target.exists())
        assertFalse(File(tempFolder.root, "${target.name}.unpacking").exists())
    }

    private fun writeZip(file: File, entries: Map<String, ByteArray>) {
        file.writeBytes(buildZipBytes(entries))
    }

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }
}
