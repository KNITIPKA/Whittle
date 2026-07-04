package com.sift.photos.image

import android.graphics.ImageDecoder
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.request.allowHardware
import coil3.size.Dimension
import java.nio.ByteBuffer

/**
 * Decodes still images with the Android platform [ImageDecoder], which supports
 * modern formats such as AVIF and HEIF that Coil's default BitmapFactory path
 * does not reliably handle. Videos are skipped so Coil's video-frame decoder
 * handles them instead.
 */
class PlatformImageDecoder(
    private val source: ImageSource,
    private val options: Options,
) : Decoder {

    override suspend fun decode(): DecodeResult {
        var sampled = false
        // Decode straight from the file when we have one; only fall back to buffering the
        // whole file into memory for pure streams.
        val decoderSource = source.fileOrNull()?.let { ImageDecoder.createSource(it.toFile()) }
            ?: ImageDecoder.createSource(ByteBuffer.wrap(source.source().readByteArray()))
        val bitmap = ImageDecoder.decodeBitmap(decoderSource) { decoder, info, _ ->
            // Hardware bitmaps (when the request allows them) draw faster and live in GPU
            // memory instead of the Java heap — fewer GC pauses on big HEIC/AVIF photos.
            decoder.allocator =
                if (options.allowHardware) ImageDecoder.ALLOCATOR_DEFAULT else ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.isMutableRequired = false
            val targetWidth = options.size.width.toPx()
            val targetHeight = options.size.height.toPx()
            val sample = calculateSampleSize(info.size.width, info.size.height, targetWidth, targetHeight)
            if (sample > 1) {
                decoder.setTargetSampleSize(sample)
                sampled = true
            }
        }
        return DecodeResult(image = bitmap.asImage(), isSampled = sampled)
    }

    private fun Dimension.toPx(fallback: Int = 2048): Int =
        (this as? Dimension.Pixels)?.px?.takeIf { it > 0 } ?: fallback

    private fun calculateSampleSize(width: Int, height: Int, targetWidth: Int, targetHeight: Int): Int {
        if (width <= 0 || height <= 0) return 1
        var sample = 1
        while (width / (sample * 2) >= targetWidth && height / (sample * 2) >= targetHeight) {
            sample *= 2
        }
        // Hard cap on the decoded dimensions. The loop above only samples when BOTH sides exceed
        // the target, so an extreme-aspect image (e.g. a 12000x800 panorama) whose short side is
        // already below target would otherwise decode at full resolution into a large software
        // bitmap and risk OutOfMemoryError. Keep halving while either side is still huge.
        while (width / sample > MAX_DECODED_DIMENSION || height / sample > MAX_DECODED_DIMENSION) {
            sample *= 2
        }
        return sample
    }

    private companion object {
        // A safe display ceiling: well above any phone screen, so normal photos are untouched,
        // but it bounds the memory of a pathological extreme-aspect image.
        const val MAX_DECODED_DIMENSION = 4096
    }

    class Factory : Decoder.Factory {
        // Only handle the formats Coil's default BitmapFactory path struggles with.
        // Everything else (JPEG/PNG/WebP) uses the faster default decoder.
        private val handledTypes = setOf("image/avif", "image/heif", "image/heic", "image/heif-sequence")

        override fun create(
            result: SourceFetchResult,
            options: Options,
            imageLoader: ImageLoader,
        ): Decoder? {
            val mime = result.mimeType?.lowercase() ?: return null
            if (mime !in handledTypes) return null
            return PlatformImageDecoder(result.source, options)
        }
    }
}
