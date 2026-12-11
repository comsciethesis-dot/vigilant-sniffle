package com.vedit.core.model.perf

import com.vedit.core.model.Fingerprint
import com.vedit.core.model.MediaItem
import com.vedit.core.model.MediaMetadata
import com.vedit.core.model.MediaType
import com.vedit.core.model.Resolution
import com.vedit.core.model.proxy.Proxies
import com.vedit.core.model.proxy.ProxyQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PRV-08: proxy sizes, bitrates, file names and which videos get one automatically. */
class ProxiesTest {
    private fun video(w: Int, h: Int, fps: Double?, fp: String = "a", type: MediaType = MediaType.VIDEO) = MediaItem(
        "m$fp", "content://x/$fp", "$fp.mp4", type,
        MediaMetadata(container = "MP4", durationUs = 10_000_000, width = w, height = h, frameRate = fps, sizeBytes = 100),
        Fingerprint(100, 10_000_000, fp, fp), 0,
    )

    private val uhd60 = 3840L * 2160 * 60

    @Test fun sizeKeepsTheAspectAndTheCodedOrientationWithEvenSides() {
        assertEquals(Resolution(1280, 720), Proxies.size(3840, 2160, ProxyQuality.STANDARD))
        assertEquals(Resolution(720, 1280), Proxies.size(2160, 3840, ProxyQuality.STANDARD))
        assertEquals(Resolution(960, 540), Proxies.size(3840, 2160, ProxyQuality.LOW))
        assertEquals(Resolution(1920, 1080), Proxies.size(3840, 2160, ProxyQuality.HIGH))
        // Odd results are rounded to even numbers, which every encoder accepts.
        val odd = Proxies.size(1001, 1000, ProxyQuality.LOW)!!
        assertEquals(0, odd.width % 2)
        assertEquals(0, odd.height % 2)
    }

    @Test fun noProxyForVideosThatAreNotLarger() {
        assertNull(Proxies.size(1280, 720, ProxyQuality.STANDARD))
        assertNull(Proxies.size(1920, 1080, ProxyQuality.HIGH))
        assertNull(Proxies.size(0, 0, ProxyQuality.LOW))
    }

    @Test fun bitrateGrowsWithSizeAndRateWithinLimits() {
        val hd = Resolution(1280, 720)
        assertEquals((1280 * 720 * 60 * Proxies.BITS_PER_PIXEL).toInt(), Proxies.bitrate(hd, 60.0))
        assertTrue(Proxies.bitrate(hd, 60.0) > Proxies.bitrate(hd, 30.0))
        assertEquals(Proxies.MIN_BITRATE, Proxies.bitrate(Resolution(320, 240), 10.0))
        assertEquals(Proxies.MAX_BITRATE, Proxies.bitrate(Resolution(1920, 1080), 240.0))
        assertEquals("unknown rate counts as 30", Proxies.bitrate(hd, 30.0), Proxies.bitrate(hd, 0.0))
    }

    @Test fun estimateIsTheBitrateOverTheDurationPlusTenPercent() {
        val hd = Resolution(1280, 720)
        val bytes = Proxies.estimateBytes(hd, 30.0, 60_000_000)
        assertEquals((Proxies.bitrate(hd, 30.0) * 60.0 / 8 * 1.1).toLong(), bytes)
    }

    @Test fun fileNameDependsOnTheFingerprintAndQualityOnly() {
        val a = video(3840, 2160, 60.0, "aa")
        val sameFile = a.copy(id = "other", uri = "content://elsewhere")
        val other = video(3840, 2160, 60.0, "bb")
        assertEquals(Proxies.fileName(a.fingerprint, ProxyQuality.STANDARD), Proxies.fileName(sameFile.fingerprint, ProxyQuality.STANDARD))
        assertNotEquals(Proxies.fileName(a.fingerprint, ProxyQuality.STANDARD), Proxies.fileName(other.fingerprint, ProxyQuality.STANDARD))
        assertNotEquals(Proxies.fileName(a.fingerprint, ProxyQuality.STANDARD), Proxies.fileName(a.fingerprint, ProxyQuality.LOW))
        assertTrue(Proxies.fileName(a.fingerprint, ProxyQuality.STANDARD).matches(Regex("[0-9a-f]{20}-720\\.mp4")))
    }

    @Test fun automaticProxiesAreForVideosTakingMoreThanAQuarterOfTheBudget() {
        // The GT 50 Pro's decoders together report one 4K 60 fps stream.
        assertTrue(Proxies.needed(video(3840, 2160, 60.0), ProxyQuality.STANDARD, uhd60))
        assertTrue(Proxies.needed(video(2160, 3840, 30.0), ProxyQuality.STANDARD, uhd60))
        assertFalse("1080p60 is exactly a quarter", Proxies.needed(video(1920, 1080, 60.0), ProxyQuality.STANDARD, uhd60))
        assertFalse("not larger than the proxy", Proxies.needed(video(1280, 720, 240.0), ProxyQuality.STANDARD, uhd60))
        assertFalse("photos never", Proxies.needed(video(8000, 6000, null, type = MediaType.IMAGE), ProxyQuality.STANDARD, uhd60))
        assertTrue("a weaker device needs proxies for 1080p60", Proxies.needed(video(1920, 1080, 60.0), ProxyQuality.STANDARD, 1920L * 1080 * 60))
        assertTrue(Proxies.helps(video(1920, 1080, 30.0), ProxyQuality.STANDARD))
        assertFalse(Proxies.helps(video(1920, 1080, 30.0), ProxyQuality.HIGH))
    }
}
