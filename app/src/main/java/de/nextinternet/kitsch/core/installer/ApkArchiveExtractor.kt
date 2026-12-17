package de.nextinternet.kitsch.core.installer

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.inject.Inject
import javax.inject.Singleton

sealed interface ApkExtractionResult {
    data class Ready(val apkFile: File, val wasUnpacked: Boolean) : ApkExtractionResult
    data class Failure(val message: String) : ApkExtractionResult
}

/**
 * Inspects a downloaded file to distinguish direct Android APKs from ZIP archives
 * that bundle an APK inside, extracting the inner APK when needed.
 */
@Singleton
class ApkArchiveExtractor @Inject constructor() {

    suspend fun prepareInstallableApk(
        downloadedFile: File,
        outputApkFile: File,
        onUnpackingStarted: suspend () -> Unit = {}
    ): ApkExtractionResult {
        if (!downloadedFile.exists() || downloadedFile.length() <= 0L) {
            return ApkExtractionResult.Failure("Downloaded file is missing or empty.")
        }

        val magicFormat = detectUnsupportedArchiveFormat(downloadedFile)
        if (magicFormat != null) {
            downloadedFile.delete()
            return ApkExtractionResult.Failure(
                "Unsupported compressed archive ($magicFormat). Only APK and ZIP files are supported."
            )
        }

        val zipResult = runCatching {
            ZipFile(downloadedFile).use { zip ->
                val entries = zip.entries().toList()
                val hasManifest = entries.any { entry ->
                    !entry.isDirectory && entry.name.equals("AndroidManifest.xml", ignoreCase = true)
                }
                if (hasManifest) {
                    return@use ZipInspection.DirectApk
                }

                val apkEntries = entries.filter { entry ->
                    !entry.isDirectory &&
                        entry.name.endsWith(".apk", ignoreCase = true) &&
                        !isIgnoredArchiveEntry(entry.name)
                }
                val bestEntry = apkEntries.sortedWith(
                    compareBy<ZipEntry> { it.name.substringAfterLast('/').contains("debug", ignoreCase = true) }
                        .thenByDescending { it.size }
                ).firstOrNull()
                    ?: return@use ZipInspection.NoApkInZip

                onUnpackingStarted()
                val parent = outputApkFile.parentFile ?: downloadedFile.parentFile
                val tempOut = File(parent, "${outputApkFile.name}.unpacking")
                zip.getInputStream(bestEntry).use { input ->
                    tempOut.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
                ZipInspection.Extracted(tempOut)
            }
        }

        val inspection = zipResult.getOrElse {
            downloadedFile.delete()
            return ApkExtractionResult.Failure("Downloaded file is not a valid APK or ZIP archive.")
        }

        return when (inspection) {
            ZipInspection.DirectApk -> {
                if (downloadedFile.absolutePath != outputApkFile.absolutePath) {
                    if (outputApkFile.exists()) outputApkFile.delete()
                    if (!downloadedFile.renameTo(outputApkFile)) {
                        downloadedFile.copyTo(outputApkFile, overwrite = true)
                        downloadedFile.delete()
                    }
                }
                ApkExtractionResult.Ready(apkFile = outputApkFile, wasUnpacked = false)
            }
            is ZipInspection.Extracted -> {
                downloadedFile.delete()
                if (outputApkFile.exists()) outputApkFile.delete()
                if (!inspection.tempApkFile.renameTo(outputApkFile)) {
                    inspection.tempApkFile.copyTo(outputApkFile, overwrite = true)
                    inspection.tempApkFile.delete()
                }
                ApkExtractionResult.Ready(apkFile = outputApkFile, wasUnpacked = true)
            }
            ZipInspection.NoApkInZip -> {
                downloadedFile.delete()
                ApkExtractionResult.Failure("Archive does not contain an Android APK.")
            }
        }
    }

    private fun isIgnoredArchiveEntry(name: String): Boolean {
        val normalized = name.replace('\\', '/')
        val fileName = normalized.substringAfterLast('/')
        return normalized.startsWith("__MACOSX/", ignoreCase = true) ||
            normalized.contains("/__MACOSX/", ignoreCase = true) ||
            fileName.startsWith("._")
    }

    private fun detectUnsupportedArchiveFormat(file: File): String? {
        val header = ByteArray(6)
        val read = runCatching {
            file.inputStream().use { it.read(header) }
        }.getOrDefault(0)
        if (read < 4) return null
        // RAR: 52 61 72 21 ("Rar!")
        if (header[0] == 0x52.toByte() && header[1] == 0x61.toByte() &&
            header[2] == 0x72.toByte() && header[3] == 0x21.toByte()
        ) {
            return "RAR"
        }
        // 7z: 37 7A BC AF 27 1C
        if (read >= 6 &&
            header[0] == 0x37.toByte() && header[1] == 0x7A.toByte() &&
            header[2] == 0xBC.toByte() && header[3] == 0xAF.toByte() &&
            header[4] == 0x27.toByte() && header[5] == 0x1C.toByte()
        ) {
            return "7z"
        }
        return null
    }

    private sealed interface ZipInspection {
        data object DirectApk : ZipInspection
        data class Extracted(val tempApkFile: File) : ZipInspection
        data object NoApkInZip : ZipInspection
    }
}
