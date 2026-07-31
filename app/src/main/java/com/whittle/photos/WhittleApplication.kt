package com.whittle.photos

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.util.DebugLogger
import coil3.video.VideoFrameDecoder
import com.whittle.photos.data.SettingsStore
import com.whittle.photos.image.GatedJxlDecoderFactory
import com.whittle.photos.image.JxlSupport
import com.whittle.photos.image.MediaStoreThumbnailFetcher
import com.whittle.photos.image.PlatformImageDecoder
import android.os.Build
import android.os.ProfilingManager
import android.os.ProfilingResult
import android.os.ProfilingTrigger
import java.util.concurrent.Executors
import java.util.function.Consumer

/**
 * Provides a custom Coil [ImageLoader] that can decode a still frame from videos
 * (for thumbnails). Still AVIF images are decoded by the Android platform decoder
 * that Coil uses by default.
 */
class WhittleApplication : Application(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        // Mirror the persisted JPEG XL setting into the image pipeline's runtime switch
        // before any image request can run.
        val settings = SettingsStore(this).load()
        JxlSupport.enabled = settings.jxlEnabled
        JxlSupport.cacheMaxBytes = settings.jxlCacheMb * 1024L * 1024L

        // Register Android 17 profiling triggers if available
        if (Build.VERSION.SDK_INT >= 37) {
            registerProfilingTriggers()
        }
    }

    private fun registerProfilingTriggers() {
        if (Build.VERSION.SDK_INT >= 37) {
            try {
                val profilingManager = getSystemService(ProfilingManager::class.java) ?: return
                val executor = Executors.newSingleThreadExecutor()

                val resultCallback = Consumer<ProfilingResult> { result ->
                    val isSuccess = result.errorCode == ProfilingResult.ERROR_NONE
                    val filePath = result.resultFilePath
                    android.util.Log.d(
                        "WhittleProfiling",
                        "Profiling result received. Success: $isSuccess, Code: ${result.errorCode}, File: $filePath"
                    )
                }

                profilingManager.registerForAllProfilingResults(executor, resultCallback)

                val triggers = ArrayList<ProfilingTrigger>()
                triggers.add(ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_OOM).build())
                triggers.add(ProfilingTrigger.Builder(ProfilingTrigger.TRIGGER_TYPE_COLD_START).build())
                
                if (Build.VERSION.SDK_INT >= 37) {
                    try {
                        val cpuKillTriggerType = ProfilingTrigger::class.java.getField("TRIGGER_TYPE_KILL_EXCESSIVE_CPU_USAGE").get(null) as Int
                        triggers.add(ProfilingTrigger.Builder(cpuKillTriggerType).build())
                    } catch (e: Exception) {
                        // Not available
                    }
                }

                profilingManager.addProfilingTriggers(triggers)
                android.util.Log.d("WhittleProfiling", "Registered OOM and Cold Start triggers successfully.")
            } catch (e: Exception) {
                android.util.Log.e("WhittleProfiling", "Failed to register profiling triggers", e)
            }
        }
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
            // Memory cache limit set to 25% of available JVM heap to prevent heavy GC pauses
            // while maintaining fast in-memory thumbnail and card cache hits.
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            // NO disk cache. Every image this app loads is a local MediaStore file that is already
            // sitting on the user's storage, and Coil's disk cache stores the *source bytes* of
            // anything that falls through to the stream pipeline — so enabling it silently wrote a
            // second copy of every full-screen photo the user looked at. A session browsing a few
            // dozen large HEICs could add hundreds of megabytes of pure duplication, which is what
            // made the app's cache balloon. The only thing worth persisting is JPEG XL, which
            // nothing on the platform can decode; MediaStoreThumbnailFetcher keeps its own small,
            // explicitly-capped tiers for that.
            .diskCachePolicy(CachePolicy.DISABLED)
            // No crossfade: images pop in the frame they're ready, which reads as faster
            // than any fade — the same choice the snappiest gallery apps make.
            // Debug builds log every image request's fetcher/decoder and outcome to logcat.
            .apply { if (BuildConfig.DEBUG) logger(DebugLogger()) }
            .build()

    /**
     * Shed memory under pressure — proportionally, not all at once.
     *
     * This used to `clear()` the entire memory cache at TRIM_MEMORY_RUNNING_LOW, which threw away
     * every decoded thumbnail on screen and forced a full re-decode storm at exactly the moment
     * the device was already struggling. Halving the cache frees comparable memory without that
     * cliff; a total clear is reserved for the levels that mean the process is about to be killed
     * anyway.
     */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val cache = SingletonImageLoader.get(this).memoryCache ?: return
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> cache.clear()
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ->
                cache.trimToSize(cache.size / 2)
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        SingletonImageLoader.get(this).memoryCache?.clear()
    }
}
