package com.whittle.photos.image

import coil3.ImageLoader
import coil3.decode.Decoder
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import com.awxkee.jxlcoder.coil.AnimatedJxlDecoder

/**
 * Runtime switch for everything JPEG XL. Mirrors the "JPEG XL support" setting; kept as a
 * plain global (set from the Application at startup and from the ViewModel on change) so the
 * image pipeline — which has no settings access — can consult it on every request.
 */
object JxlSupport {
    @Volatile var enabled: Boolean = false

    /** Total on-disk budget for the two JXL caches, split full-size-heavy. This is the app's only
     *  persistent image cache — Coil's own disk cache is deliberately off. */
    @Volatile var cacheMaxBytes: Long = 256L * 1024 * 1024

    val fullCacheBytes: Long get() = cacheMaxBytes * 4 / 5
    val thumbCacheBytes: Long get() = cacheMaxBytes / 5
}

/** [AnimatedJxlDecoder] that simply doesn't exist while JPEG XL support is switched off —
 *  wrapped rather than conditionally registered so the toggle works without an app restart. */
class GatedJxlDecoderFactory : Decoder.Factory {
    private val delegate = AnimatedJxlDecoder.Factory()

    override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? =
        if (JxlSupport.enabled) delegate.create(result, options, imageLoader) else null
}
