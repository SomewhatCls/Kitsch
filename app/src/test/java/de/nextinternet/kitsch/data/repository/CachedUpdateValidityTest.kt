package de.nextinternet.kitsch.data.repository

import de.nextinternet.kitsch.core.database.CachedGameUpdateEntity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CachedUpdateValidityTest {

    private fun sampleCached(
        versionCode: Long = 100L,
        lastUpdateTime: Long = 1_700_000_000_000L
    ) = CachedGameUpdateEntity(
        gameId = 42L,
        packageName = "io.anuke.mindustry",
        uploadJson = null,
        downloadKeyId = null,
        checkedAtMillis = 1_700_000_001_000L,
        installedVersionCodeAtCheck = versionCode,
        installedLastUpdateTimeAtCheck = lastUpdateTime
    )

    @Test
    fun `cached update remains valid when package versionCode and lastUpdateTime match`() {
        val cached = sampleCached()
        val live = PackageFingerprint(
            versionCode = 100L,
            versionName = "146",
            lastUpdateTime = 1_700_000_000_000L
        )
        assertTrue(LibraryRepository.isCachedUpdateStillValidForPackage(cached, live))
    }

    @Test
    fun `cached update is invalidated when updated externally via Play Store or F-Droid`() {
        val cached = sampleCached(versionCode = 100L, lastUpdateTime = 1_700_000_000_000L)
        val live = PackageFingerprint(
            versionCode = 105L,
            versionName = "147",
            lastUpdateTime = 1_700_050_000_000L
        )
        assertFalse(LibraryRepository.isCachedUpdateStillValidForPackage(cached, live))
    }

    @Test
    fun `cached update is invalidated when package is reinstalled with different lastUpdateTime`() {
        val cached = sampleCached(versionCode = 100L, lastUpdateTime = 1_700_000_000_000L)
        val live = PackageFingerprint(
            versionCode = 100L,
            versionName = "146",
            lastUpdateTime = 1_700_099_000_000L
        )
        assertFalse(LibraryRepository.isCachedUpdateStillValidForPackage(cached, live))
    }

    @Test
    fun `cached update is invalidated when package is uninstalled`() {
        val cached = sampleCached()
        assertFalse(LibraryRepository.isCachedUpdateStillValidForPackage(cached, null))
    }
}
