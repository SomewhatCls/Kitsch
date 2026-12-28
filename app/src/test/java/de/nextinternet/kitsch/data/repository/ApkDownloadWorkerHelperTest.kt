package de.nextinternet.kitsch.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkDownloadWorkerHelperTest {

    @Test
    fun `parseTotalBytesFromContentRange extracts total size from 206 and 416 headers`() {
        assertEquals(1048576L, ApkDownloadWorker.parseTotalBytesFromContentRange("bytes 524288-1048575/1048576"))
        assertEquals(5000L, ApkDownloadWorker.parseTotalBytesFromContentRange("bytes */5000"))
        assertNull(ApkDownloadWorker.parseTotalBytesFromContentRange("bytes 0-100/*"))
        assertNull(ApkDownloadWorker.parseTotalBytesFromContentRange(null))
        assertNull(ApkDownloadWorker.parseTotalBytesFromContentRange(""))
    }

    @Test
    fun `parseContentRange validates range start, end, and total for safe HTTP 206 resume`() {
        val valid = ApkDownloadWorker.parseContentRange("bytes 524288-1048575/1048576")
        assertEquals(ApkDownloadWorker.ContentRangeInfo(524288L, 1048575L, 1048576L), valid)

        val unknownTotal = ApkDownloadWorker.parseContentRange("bytes 100-199/*")
        assertEquals(ApkDownloadWorker.ContentRangeInfo(100L, 199L, null), unknownTotal)

        assertNull(ApkDownloadWorker.parseContentRange("bytes */5000"))
        assertNull(ApkDownloadWorker.parseContentRange("bytes 200-100/5000"))
        assertNull(ApkDownloadWorker.parseContentRange("items 0-10/20"))
        assertNull(ApkDownloadWorker.parseContentRange(null))
    }

    @Test
    fun `buildSafeApkFilename produces deterministic filename for resume matching`() {
        val first = ApkDownloadWorker.buildSafeApkFilename("My Game v1.0.apk", gameId = 42L, uploadId = 99L)
        val second = ApkDownloadWorker.buildSafeApkFilename("My Game v1.0.apk", gameId = 42L, uploadId = 99L)
        assertEquals("g42_u99_My_Game_v1.0.apk", first)
        assertEquals(first, second)
    }

    @Test
    fun `ActiveDownloadRegistry cancels registered callback and handles pre-cancelled race`() {
        val registry = ActiveDownloadRegistry()
        var cancelledA = false
        registry.register("work-a") { cancelledA = true }
        registry.cancel("work-a")
        assertTrue(cancelledA)
        assertTrue(registry.isCancelled("work-a"))
        registry.unregister("work-a")
        assertFalse(registry.isCancelled("work-a"))

        // Cancelled before register (e.g., cancelled while queued before worker starts)
        var cancelledB = false
        registry.cancel("work-b")
        registry.register("work-b") { cancelledB = true }
        assertTrue(cancelledB)
    }

    @Test
    fun `ActiveDownloadRegistry pauseAllActive aborts active call without marking cancelled`() {
        val registry = ActiveDownloadRegistry()
        var aborted = false
        registry.register("work-p") { aborted = true }
        registry.pauseAllActive()
        assertTrue(aborted)
        assertFalse(registry.isCancelled("work-p"))
    }
}
