package de.nextinternet.kitsch.data.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVersionComparatorTest {

    @Test
    fun `newer minor and patch versions are detected`() {
        assertTrue(AppVersionComparator.isNewerVersion("v1.0.1", "1.0.0"))
        assertTrue(AppVersionComparator.isNewerVersion("1.1.0", "1.0.9"))
        assertTrue(AppVersionComparator.isNewerVersion("v2.0.0", "1.9.9"))
        assertTrue(AppVersionComparator.isNewerVersion("v1.10.0", "1.2.0"))
    }

    @Test
    fun `same or older versions are not treated as newer`() {
        assertFalse(AppVersionComparator.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(AppVersionComparator.isNewerVersion("1.0.0", "v1.0.0"))
        assertFalse(AppVersionComparator.isNewerVersion("0.9.9", "1.0.0"))
        assertFalse(AppVersionComparator.isNewerVersion("v1.2.0", "1.10.0"))
    }

    @Test
    fun `stable release is newer than prerelease of same version`() {
        assertTrue(AppVersionComparator.isNewerVersion("1.1.0", "1.1.0-rc.1"))
        assertFalse(AppVersionComparator.isNewerVersion("1.1.0-beta.2", "1.1.0"))
        assertTrue(AppVersionComparator.isNewerVersion("1.1.0-beta.10", "1.1.0-beta.2"))
        assertTrue(AppVersionComparator.isNewerVersion("1.1.0-rc.1", "1.1.0-beta.9"))
    }

    @Test
    fun `selectBestApkAsset prefers release apk over debug and non-apk files`() {
        val assets = listOf(
            GitHubReleaseAssetDto(
                name = "checksums.txt",
                browserDownloadUrl = "https://github.com/SomewhatCls/Kitsch/releases/download/v1.1.0/checksums.txt",
                size = 256L
            ),
            GitHubReleaseAssetDto(
                name = "kitsch-debug.apk",
                browserDownloadUrl = "https://github.com/SomewhatCls/Kitsch/releases/download/v1.1.0/kitsch-debug.apk",
                size = 8_000_000L
            ),
            GitHubReleaseAssetDto(
                name = "kitsch-v1.1.0-release.apk",
                browserDownloadUrl = "https://github.com/SomewhatCls/Kitsch/releases/download/v1.1.0/kitsch-v1.1.0-release.apk",
                size = 6_500_000L
            )
        )

        val selected = AppVersionComparator.selectBestApkAsset(assets)
        assertNotNull(selected)
        assertEquals("kitsch-v1.1.0-release.apk", selected?.name)
    }

    @Test
    fun `toReleaseInfo ignores draft releases and maps valid release`() {
        val draft = GitHubReleaseDto(tagName = "v1.2.0", draft = true)
        assertNull(AppVersionComparator.toReleaseInfo(draft))

        val valid = GitHubReleaseDto(
            tagName = "v1.2.0",
            name = "Kitsch 1.2.0",
            body = "- Added self-updater\n- Bug fixes",
            htmlUrl = "https://github.com/SomewhatCls/Kitsch/releases/tag/v1.2.0",
            assets = listOf(
                GitHubReleaseAssetDto(
                    name = "Kitsch-1.2.0.apk",
                    browserDownloadUrl = "https://github.com/SomewhatCls/Kitsch/releases/download/v1.2.0/Kitsch-1.2.0.apk",
                    size = 5_242_880L
                )
            )
        )
        val info = AppVersionComparator.toReleaseInfo(valid)
        assertNotNull(info)
        assertEquals("v1.2.0", info?.versionTag)
        assertEquals("1.2.0", info?.normalizedVersion)
        assertEquals("Kitsch 1.2.0", info?.title)
        assertEquals(5_242_880L, info?.apkSizeBytes)
        assertEquals(
            "https://github.com/SomewhatCls/Kitsch/releases/download/v1.2.0/Kitsch-1.2.0.apk",
            info?.apkDownloadUrl
        )
    }
}
