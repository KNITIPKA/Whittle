package com.sift.photos

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.crossfade
import coil3.util.DebugLogger
import coil3.video.VideoFrameDecoder
import com.sift.photos.data.SettingsStore
import com.sift.photos.image.GatedJxlDecoderFactory
import com.sift.photos.image.JxlSupport
import com.sift.photos.image.MediaStoreThumbnailFetcher
import com.sift.photos.image.PlatformImageDecoder

/**
 * Provides a custom Coil [ImageLoader] that can decode a still frame from videos
 * (for thumbnails). Still AVIF images are decoded by the Android platform decoder
 * that Coil uses by default.
 */
class SiftApplication : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        // Mirror the persisted JPEG XL setting into the image pipeline's runtime switch
        // before any image request can run.
        val settings = SettingsStore(this).load()
        JxlSupport.enabled = settings.jxlEnabled
        JxlSupport.cacheMaxBytes = settings.jxlCacheMb * 1024L * 1024L
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                // Grid-sized requests are served from the system's persistent thumbnail
                // cache (fast, and free of any app-side disk usage); everything below
                // only sees the full-size requests that fall through.
                add(MediaStoreThumbnailFetcher.Factory(context))
                // JPEG XL first: it claims files by their JXL magic bytes (the platform can't
                // decode them at all). Handles both still and animated JXL, scaled to size.
                // Gated: inert while JPEG XL support is switched off in settings.
                add(GatedJxlDecoderFactory())
                // Order matters: claim still images (incl. AVIF/HEIF) first, then videos.
                add(PlatformImageDecoder.Factory())
                add(VideoFrameDecoder.Factory())
            }
            // Roomier in-memory cache than Coil's default: thumbnails are small, so this
            // buys a lot of scroll-back distance (and deck undo re-shows) per megabyte.
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.35)
                    .build()
            }
            // The on-disk cache is deliberately OFF. Every image here is one of the user's
            // own local files, so a persistent disk cache would just silently grow the app's
            // storage with downscaled duplicates of photos that are already on the device
            // (and are often about to be deleted) — wasteful, and at odds with the app's
            // "nothing leaves your device" promise. The system thumbnail cache (above) plus
            // the in-memory cache keep scrolling and the swipe deck instant without it.
            .diskCachePolicy(CachePolicy.DISABLED)
            // Short crossfade: enough to soften a thumbnail popping in, but quick enough
            // that a fast scroll reads as instant rather than a wall of fades.
            .crossfade(100)
            // Debug builds log every image request's fetcher/decoder and outcome to logcat.
            .apply { if (BuildConfig.DEBUG) logger(DebugLogger()) }
            .build()
}
