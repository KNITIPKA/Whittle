package com.whittle.photos

import com.whittle.photos.image.MAX_DECODED_DIMENSION
import com.whittle.photos.image.MAX_LARGE_DECODE_PIXELS
import com.whittle.photos.image.sampleSizeFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * How much a photo is allowed to cost to decode.
 *
 * Motivated by real files on the test device: ~105 MB PNGs at 5569x3817 that simply never appeared,
 * because they were handed to the generic pipeline to buffer and decode whole — for a 360 px grid
 * tile as much as for a full-screen card. The fetcher now samples them down off the file
 * descriptor, and this pins the arithmetic that decides by how much.
 */
class LargeImageSampleSizeTest {

    /** Bytes an ARGB_8888 bitmap of the sampled result would occupy. */
    private fun decodedBytes(width: Int, height: Int, sample: Int): Long =
        (width / sample).toLong() * (height / sample).toLong() * 4L

    @Test
    fun `the real 105MB screenshot decodes small enough for a grid tile`() {
        val w = 5569
        val h = 3817
        val sample = sampleSizeFor(w, h, targetWidth = 360, targetHeight = 360)

        val bytes = decodedBytes(w, h, sample)
        assertTrue("a grid thumbnail must not cost megabytes: was ${bytes / 1024} KB", bytes < 4L * 1024 * 1024)
        assertTrue("must still cover the requested size", w / sample >= 360)
    }

    /**
     * The bug that made every thumbnail in the gallery disappear for ~30 seconds after opening one
     * 105 MB photo.
     *
     * The per-side rule stops as soon as *either* side reaches the target, so on a landscape photo
     * against a portrait card target it stopped almost immediately: 2784x1908, a 20 MB software
     * bitmap. A couple of those evict essentially the whole memory cache. The total-pixel cap is
     * what keeps it honest.
     */
    @Test
    fun `the same photo stays bounded at full-screen card size`() {
        val w = 5569
        val h = 3817
        val sample = sampleSizeFor(w, h, targetWidth = 1080, targetHeight = 2100, maxPixels = MAX_LARGE_DECODE_PIXELS)

        val bytes = decodedBytes(w, h, sample)
        assertTrue("a card decode must not evict the cache: was ${bytes / 1024 / 1024} MB", bytes <= 8L * 1024 * 1024)
        assertTrue(w / sample <= MAX_DECODED_DIMENSION)
        assertTrue(h / sample <= MAX_DECODED_DIMENSION)
        // Still comfortably sharper than the 1080-wide card it is drawn into.
        assertTrue("must not be under-resolved for the card", w / sample >= 1080)
    }

    @Test
    fun `every oversized photo on the test device decodes within the cap`() {
        // The real files: sizes read off the device with adb.
        val realFiles = listOf(5569 to 3817, 5895 to 3371, 4728 to 3936)
        for ((w, h) in realFiles) {
            for ((tw, th) in listOf(360 to 360, 1080 to 2100)) {
                val sample = sampleSizeFor(w, h, tw, th, maxPixels = MAX_LARGE_DECODE_PIXELS)
                val px = (w / sample).toLong() * (h / sample).toLong()
                assertTrue("${w}x$h at ${tw}x$th decoded $px px", px <= MAX_LARGE_DECODE_PIXELS)
            }
        }
    }

    @Test
    fun `the pixel cap never shrinks a grid thumbnail that was already fine`() {
        val w = 5569
        val h = 3817
        val withoutCap = sampleSizeFor(w, h, 360, 360)
        val withCap = sampleSizeFor(w, h, 360, 360, maxPixels = MAX_LARGE_DECODE_PIXELS)
        assertEquals("grid tiles were never the problem and must not lose quality", withoutCap, withCap)
    }

    @Test
    fun `an extreme-aspect panorama is still capped`() {
        // The short side is already under target, so halving "until both fit" would never trigger.
        val w = 12000
        val h = 800
        val sample = sampleSizeFor(w, h, targetWidth = 1080, targetHeight = 2400)

        assertTrue("the long side must be brought under the ceiling", w / sample <= MAX_DECODED_DIMENSION)
        assertTrue(decodedBytes(w, h, sample) < 16L * 1024 * 1024)
    }

    @Test
    fun `an ordinary photo is not downsampled for a full-screen card`() {
        // A normal 12 MP camera shot at card size should be left alone.
        assertEquals(1, sampleSizeFor(4032, 3024, targetWidth = 1080, targetHeight = 2400))
    }

    @Test
    fun `an image already smaller than the target is never sampled`() {
        assertEquals(1, sampleSizeFor(200, 150, targetWidth = 1080, targetHeight = 2400))
    }

    @Test
    fun `sample size is always a usable power of two`() {
        for ((w, h) in listOf(5569 to 3817, 12000 to 800, 4032 to 3024, 9000 to 9000, 1 to 1)) {
            val sample = sampleSizeFor(w, h, 360, 360)
            assertTrue("sample must be >= 1", sample >= 1)
            assertEquals("BitmapFactory only honours powers of two", 0, sample and (sample - 1))
        }
    }

    @Test
    fun `degenerate dimensions do not blow up`() {
        assertEquals(1, sampleSizeFor(0, 0, 360, 360))
        assertEquals(1, sampleSizeFor(-5, 100, 360, 360))
        // A zero target must not cause a runaway loop or a divide by zero.
        assertTrue(sampleSizeFor(5569, 3817, 0, 0) >= 1)
    }
}
