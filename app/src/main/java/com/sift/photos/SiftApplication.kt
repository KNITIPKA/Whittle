package com.sift.photos

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.sift.photos.image.PlatformImageDecoder

/**
 * Provides a custom Coil [ImageLoader] that can decode a still frame from videos
 * (for thumbnails). Still AVIF images are decoded by the Android platform decoder
 * that Coil uses by default.
 */
class SiftApplication : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                // Order matters: claim still images (incl. AVIF/HEIF) first, then videos.
                add(PlatformImageDecoder.Factory())
                add(VideoFrameDecoder.Factory())
            }
            // The on-disk cache is deliberately OFF. Every image here is one of the user's
            // own local files, so a persistent disk cache would just silently grow the app's
            // storage with downscaled duplicates of photos that are already on the device
            // (and are often about to be deleted) — wasteful, and at odds with the app's
            // "nothing leaves your device" promise. Coil's default in-memory cache keeps
            // scrolling and the swipe deck instant within a session without touching disk.
            .diskCachePolicy(CachePolicy.DISABLED)
            .crossfade(true)
            .build()
}
