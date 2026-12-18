package de.nextinternet.kitsch.data.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GitHubReleaseDto(
    @SerialName("tag_name") val tagName: String = "",
    @SerialName("name") val name: String? = null,
    @SerialName("body") val body: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("draft") val draft: Boolean = false,
    @SerialName("prerelease") val prerelease: Boolean = false,
    @SerialName("assets") val assets: List<GitHubReleaseAssetDto> = emptyList()
)

@Serializable
data class GitHubReleaseAssetDto(
    @SerialName("name") val name: String = "",
    @SerialName("browser_download_url") val browserDownloadUrl: String = "",
    @SerialName("size") val size: Long = 0L,
    @SerialName("content_type") val contentType: String? = null
)

data class AppReleaseInfo(
    val versionTag: String,
    val normalizedVersion: String,
    val title: String,
    val releaseNotes: String,
    val releaseUrl: String,
    val apkDownloadUrl: String?,
    val apkAssetName: String?,
    val apkSizeBytes: Long
)

object AppVersionComparator {

    fun normalizeVersion(raw: String): String {
        return raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore("+")
            .trim()
    }

    /**
     * Returns true if [candidate] is strictly newer than [current].
     */
    fun isNewerVersion(candidate: String, current: String): Boolean {
        return compareVersions(candidate, current) > 0
    }

    /**
     * Semantic-version-aware comparator:
     * - Strips leading `v`/`V` and trailing `+build` metadata.
     * - Compares dot-separated numeric core parts numerically (`1.10.0 > 1.2.0`).
     * - A stable release is newer than a pre-release of the same core (`1.1.0 > 1.1.0-rc.1`).
     * - Pre-release identifiers are compared segment by segment (numeric numerically, otherwise lexicographically).
     */
    fun compareVersions(a: String, b: String): Int {
        val parsedA = parse(a)
        val parsedB = parse(b)

        val maxCore = maxOf(parsedA.core.size, parsedB.core.size)
        for (i in 0 until maxCore) {
            val partA = parsedA.core.getOrElse(i) { 0 }
            val partB = parsedB.core.getOrElse(i) { 0 }
            if (partA != partB) return partA.compareTo(partB)
        }

        val preA = parsedA.preRelease
        val preB = parsedB.preRelease
        if (preA.isEmpty() && preB.isEmpty()) return 0
        if (preA.isEmpty()) return 1
        if (preB.isEmpty()) return -1

        val maxPre = maxOf(preA.size, preB.size)
        for (i in 0 until maxPre) {
            if (i >= preA.size) return -1
            if (i >= preB.size) return 1
            val segA = preA[i]
            val segB = preB[i]
            val numA = segA.toLongOrNull()
            val numB = segB.toLongOrNull()
            val cmp = when {
                numA != null && numB != null -> numA.compareTo(numB)
                numA != null -> -1
                numB != null -> 1
                else -> segA.compareTo(segB, ignoreCase = true)
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    fun selectBestApkAsset(assets: List<GitHubReleaseAssetDto>): GitHubReleaseAssetDto? {
        val apkAssets = assets.filter { asset ->
            asset.browserDownloadUrl.isNotBlank() &&
                (asset.name.endsWith(".apk", ignoreCase = true) ||
                    asset.contentType.equals("application/vnd.android.package-archive", ignoreCase = true))
        }
        if (apkAssets.isEmpty()) return null

        return apkAssets.maxByOrNull { asset ->
            val lower = asset.name.lowercase()
            var score = 0
            if (lower.contains("release")) score += 20
            if (!lower.contains("debug")) score += 10
            if (!lower.contains("androidtest") && !lower.contains("test")) score += 10
            if (lower.contains("universal") || (!lower.contains("arm64") && !lower.contains("armeabi") && !lower.contains("x86"))) {
                score += 5
            }
            score
        }
    }

    fun toReleaseInfo(dto: GitHubReleaseDto): AppReleaseInfo? {
        if (dto.draft || dto.tagName.isBlank()) return null
        val normalized = normalizeVersion(dto.tagName)
        if (normalized.isBlank()) return null
        val bestApk = selectBestApkAsset(dto.assets)
        val displayTitle = dto.name?.takeIf { it.isNotBlank() } ?: dto.tagName
        return AppReleaseInfo(
            versionTag = dto.tagName.trim(),
            normalizedVersion = normalized,
            title = displayTitle.trim(),
            releaseNotes = dto.body.orEmpty().trim(),
            releaseUrl = dto.htmlUrl.trim(),
            apkDownloadUrl = bestApk?.browserDownloadUrl,
            apkAssetName = bestApk?.name,
            apkSizeBytes = bestApk?.size ?: 0L
        )
    }

    private data class ParsedVersion(
        val core: List<Int>,
        val preRelease: List<String>
    )

    private fun parse(raw: String): ParsedVersion {
        val cleaned = normalizeVersion(raw)
        val dashIdx = cleaned.indexOf('-')
        val coreStr = if (dashIdx >= 0) cleaned.substring(0, dashIdx) else cleaned
        val preStr = if (dashIdx >= 0) cleaned.substring(dashIdx + 1) else ""

        val coreParts = coreStr.split('.')
            .mapNotNull { segment ->
                val digits = segment.takeWhile { it.isDigit() }
                digits.toIntOrNull()
            }
            .ifEmpty { listOf(0) }

        val preParts = if (preStr.isBlank()) {
            emptyList()
        } else {
            preStr.split('.', '-').filter { it.isNotBlank() }
        }
        return ParsedVersion(core = coreParts, preRelease = preParts)
    }
}
