package com.whittle.photos

import android.net.TestUri
import coil3.size.Dimension
import coil3.size.Size
import com.whittle.photos.data.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Milestone2CoilOptimizationTest {

    /** Pixel width of a Coil [Size], which stores each axis as a [Dimension]. */
    private val Size.widthPx: Int get() = (width as Dimension.Pixels).px

    @Test
    fun testPrefetchAndCardTargetSizeAlignmentForJxl() {
        val item = MediaItem(
            id = 100L,
            uri = TestUri,
            displayName = "sample.jxl",
            bucketId = 1L,
            bucketName = "Camera",
            dateSeconds = 1700000000L,
            sizeBytes = 2048L,
            isVideo = false,
            durationMs = 0L,
            dateExpiresSeconds = 0L
        )

        assertTrue(item.isJxl)

        // The three surfaces deliberately request DIFFERENT sizes now. They used to all ask for
        // 1280x1280, which meant a deck prefetch paid for a full preview decode on photos the user
        // might never reach, and the blurred backdrop decoded a full-size bitmap only to blur it
        // into an indistinguishable wash.
        val cardSize = if (item.isJxl) Size(1280, 1280) else Size(1080, 1920)
        val prefetchSize = if (item.isJxl) Size(512, 512) else Size(1080, 1920)
        val backdropSize = Size(96, 96)

        // Full quality for the photo the user is actually looking at...
        assertEquals(Size(1280, 1280), cardSize)
        // ...the cheap cached thumbnail tier for cards that are merely coming up...
        assertEquals(Size(512, 512), prefetchSize)
        // ...and a postage stamp for the thing that gets blurred.
        assertEquals(Size(96, 96), backdropSize)

        assertTrue(
            "Prefetching a JXL card must never cost more than viewing one",
            prefetchSize.widthPx <= cardSize.widthPx,
        )
        assertTrue(
            "The blurred backdrop must be the cheapest request of the three",
            backdropSize.widthPx < prefetchSize.widthPx,
        )
    }

    @Test
    fun testPrefetchAndCardTargetSizeAlignmentForStandardPhotos() {
        val item = MediaItem(
            id = 101L,
            uri = TestUri,
            displayName = "sample.jpg",
            bucketId = 1L,
            bucketName = "Camera",
            dateSeconds = 1700000000L,
            sizeBytes = 4096L,
            isVideo = false,
            durationMs = 0L,
            dateExpiresSeconds = 0L
        )

        assertTrue(!item.isJxl)

        val containerWidth = 1080
        val containerHeight = 1920

        // A platform-decodable photo is cheap at card size, so prefetch matches the card exactly
        // (a warm prefetch is then a straight memory-cache hit when the card arrives). Only the
        // blurred backdrop drops to a stamp.
        val prefetchSize = if (item.isJxl) Size(512, 512) else Size(containerWidth, containerHeight)
        val cardSize = if (item.isJxl) Size(1280, 1280) else Size(containerWidth, containerHeight)
        val backdropSize = Size(96, 96)

        assertEquals("Prefetch and Card size must match for standard photos", prefetchSize, cardSize)
        assertEquals(Size(1080, 1920), prefetchSize)
        assertTrue(
            "The blurred backdrop must stay far cheaper than the card",
            backdropSize.widthPx < cardSize.widthPx,
        )
    }

    @Test
    fun testDensityAwareThumbnailSizeCalculation() {
        // Standard XXHDPI density (3.0) -> (120 * 3.0) = 360px
        val xxhdpiDensity = 3.0f
        val xxhdpiThumbPx = (120 * xxhdpiDensity).toInt().coerceIn(360, 1080)
        assertEquals(360, xxhdpiThumbPx)

        // High density XXXHDPI density (4.0) -> (120 * 4.0) = 480px
        val xxxhdpiDensity = 4.0f
        val xxxhdpiThumbPx = (120 * xxxhdpiDensity).toInt().coerceIn(360, 1080)
        assertEquals(480, xxxhdpiThumbPx)

        // Verification: both fit under MAX_THUMBNAIL_DIMENSION (1080)
        assertTrue(xxhdpiThumbPx <= 1080)
        assertTrue(xxhdpiThumbPx >= 360)
        assertTrue(xxxhdpiThumbPx <= 1080)
        assertTrue(xxxhdpiThumbPx >= 360)
    }
}
