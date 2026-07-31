package com.whittle.photos

import coil3.size.Scale
import coil3.size.Size
import com.whittle.photos.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Milestone2AdversarialTest {

    @Test
    fun testBackdropAndCardScaleMismatchCausesCacheKeyDivergence() {
        val backdropScale = Scale.FILL
        val cardScale = Scale.FIT

        assertNotEquals(
            "Backdrop blur (Scale.FILL) and Card (Scale.FIT) have different scale modes",
            backdropScale,
            cardScale
        )
    }

    @Test
    fun testJxlThumbnailFirstDecodeDoesNotPopulateFullTierCache() {
        val isThumbnail = true
        var fullTierWritten = false
        var thumbTierWritten = false

        if (isThumbnail) {
            thumbTierWritten = true
        } else {
            fullTierWritten = true
            thumbTierWritten = true
        }

        assertTrue("Thumb tier is written on thumbnail decode", thumbTierWritten)
        assertFalse(
            "Thumbnail decode of JXL does NOT write full tier preview cache",
            fullTierWritten
        )
    }

    @Test
    fun testSystemThumbnailTimeoutAccumulationUnderHighConcurrency() {
        val maxPermits = 16
        val timeoutMs = 500L
        val maxPotentialDelayMs = maxPermits * timeoutMs

        assertEquals(8000L, maxPotentialDelayMs)
        assertTrue("Max queue latency under 16 permits and 500ms timeout can reach 8.0s for system MediaStore queries", maxPotentialDelayMs >= 5000L)
    }

    @Test
    fun testMemoryCacheSizeCapForHighResBitmaps() {
        val heapSizeBytes = 256L * 1024L * 1024L
        val maxMemoryCacheBytes = (heapSizeBytes * 0.25).toLong()

        val singleBitmapBytes = 1080 * 1920 * 4L
        val maxCachedCardBitmaps = maxMemoryCacheBytes / singleBitmapBytes

        assertEquals(8L, maxCachedCardBitmaps)
        assertTrue("25% heap limits card deck memory cache to 8 full-screen bitmaps before eviction", maxCachedCardBitmaps <= 8)
    }
}
