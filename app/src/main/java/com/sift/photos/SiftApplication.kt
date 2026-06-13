package com.sift.photos

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder

/**
 * Provides a custom Coil [ImageLoader] that can decode a still frame from videos
 * (for thumbnails). Still AVIF images are decoded by the Android platform decoder
 * that Coil uses by default.
 */
class SiftApplication : Application(), SingletonImageLoader.Factory {
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .crossfade(true)
            .build()
}
