package com.whittle.photos.image

/**
 * A safe ceiling on decoded dimensions. Well above any phone screen, so ordinary photos are
 * untouched, but it bounds the memory of a pathological image — an extreme-aspect panorama, or one
 * of the ~20 Mpx / 100 MB screenshots that turn up in forwarded chats.
 */
internal const val MAX_DECODED_DIMENSION = 4096

/**
 * Pixel ceiling for the fetcher's oversized-original path.
 *
 * [MAX_DECODED_DIMENSION] alone is not enough of a bound: it constrains each side separately, so a
 * 5569x3817 photo passes at 2784x1908 — 5.3 megapixels, a **20 MB** software bitmap. Two of those
 * evict essentially the whole memory cache, which is exactly what made every thumbnail in the
 * gallery vanish for half a minute after opening one 105 MB PNG. 4 MP still comfortably exceeds any
 * phone screen for a photo drawn to fit.
 */
internal const val MAX_LARGE_DECODE_PIXELS = 4_000_000L

/**
 * The `inSampleSize` / `setTargetSampleSize` factor for decoding a [width] x [height] source down
 * to roughly [targetWidth] x [targetHeight].
 *
 * Shared by the platform decoder and the fetcher's large-original path so the two can never
 * disagree about how much a photo is allowed to cost.
 *
 * [maxPixels], when given, caps the total size of the result — see [MAX_LARGE_DECODE_PIXELS]. The
 * per-side rule below is deliberately conservative (it stops as soon as *either* side reaches the
 * target, so a cropped thumbnail is never under-resolved), which means on a source whose aspect
 * ratio is very different from the target it can stop while the image is still enormous.
 */
internal fun sampleSizeFor(
    width: Int,
    height: Int,
    targetWidth: Int,
    targetHeight: Int,
    maxPixels: Long = Long.MAX_VALUE,
): Int {
    if (width <= 0 || height <= 0) return 1
    var sample = 1
    val tw = targetWidth.coerceAtLeast(1)
    val th = targetHeight.coerceAtLeast(1)
    while (width / (sample * 2) >= tw && height / (sample * 2) >= th) {
        sample *= 2
    }
    // The loop above only halves while BOTH sides still exceed the target, so an extreme-aspect
    // image (a 12000x800 panorama) whose short side is already under target would decode at full
    // resolution into a huge bitmap. Keep halving while EITHER side is still oversized.
    while (width / sample > MAX_DECODED_DIMENSION || height / sample > MAX_DECODED_DIMENSION) {
        sample *= 2
    }
    // Finally, bound the total. Guard on the dimensions staying positive so a degenerate input
    // can't spin here.
    while (
        maxPixels != Long.MAX_VALUE &&
        width / sample > 1 && height / sample > 1 &&
        (width / sample).toLong() * (height / sample).toLong() > maxPixels
    ) {
        sample *= 2
    }
    return sample
}
