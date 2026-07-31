package com.whittle.photos.image

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.CancellationSignal
import android.os.Process
import android.provider.MediaStore
import coil3.ImageLoader
import coil3.Uri
import coil3.asImage
import coil3.decode.DataSource
import coil3.decode.ImageSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.size.Dimension
import com.awxkee.jxlcoder.JxlAnimatedImage
import com.awxkee.jxlcoder.JxlCoder
import com.awxkee.jxlcoder.PreferredColorConfig
import com.awxkee.jxlcoder.ScaleMode
import kotlinx.coroutines.launch
import okio.Buffer
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.BufferedSource
import okio.buffer
import okio.source

/** Requests at or below this edge length are "thumbnails" (grid cells, covers, the deck's
 *  blurred backdrop); anything larger is a full-screen view (deck cards, the bin viewer). */
private const val MAX_THUMBNAIL_DIMENSION = 1080

/** How long the system thumbnail provider gets to answer. Normally it replies in a few ms,
 *  but after bulk restores/deletes MediaProvider can be busy re-generating thumbnails for
 *  many seconds — without this cap every grid tile would sit blank waiting its turn. Past
 *  the cap we decode the original ourselves, which is bounded and fast at grid sizes.
 *
 *  Raised from 500 ms alongside the smaller gate below: with fewer requests in flight each one
 *  gets a real chance to finish, and a system thumbnail is always cheaper than the fallback
 *  decode, so it is worth waiting slightly longer for. */
private const val SYSTEM_THUMBNAIL_TIMEOUT_MS = 700L

/**
 * At most this many concurrent system thumbnail requests.
 *
 * MediaProvider answers these from a single sqlite-backed process, so this is a queue, not a pool:
 * past a handful, extra concurrency only makes every request wait longer. At 16 a fast scroll would
 * saturate it, every request would then blow the timeout, and each tile would fall through to
 * decoding the full original — paying for the abandoned provider call *and* the fallback. Six keeps
 * the provider responsive enough that the fast path actually stays the fast path.
 */
private val systemLoadGate = Semaphore(6)

private val fetcherScope = kotlinx.coroutines.CoroutineScope(Dispatchers.IO + kotlinx.coroutines.SupervisorJob())

/** Requests larger than this bypass the fetcher entirely (→ transient native-resolution decode
 *  through the gated AnimatedJxlDecoder). That's the zoom path: it lives only in the memory
 *  cache and is NEVER written to disk — persisting native-res JPEGs (tried once) makes every
 *  cache write/read several times slower and lets a couple of photos evict the whole
 *  thumbnail memory cache. The same trade ReFra makes: its full-res bitmap exists only while
 *  the viewer is open. */
private const val MAX_HANDLED_DIMENSION = 2500

private const val MAX_JXL_DECODE_DIMENSION = 4096
private const val JXL_THUMB_SIDE = 512

/**
 * Originals at or above this size are decoded by the fetcher itself, sampled off the file
 * descriptor, rather than being handed to the generic pipeline as a stream to buffer and decode
 * whole. Set well above any normal camera photo (a 50 MP HEIC is ~15 MB) so the ordinary path is
 * untouched — this is only for the outliers that otherwise fail to load at all.
 */
private const val LARGE_ORIGINAL_BYTES = 16L * 1024 * 1024

/**
 * ...and this many pixels. Both conditions must hold: a big file with modest dimensions decodes
 * quickly, and it is the pixel count that drives the inflate cost. 8 MP is well above any camera
 * photo the ordinary path already handles well.
 */
private const val LARGE_ORIGINAL_PIXELS = 8_000_000L


/** The two persistent JXL cache tiers: a small grid thumbnail, and a screen-sized decode for
 *  full-screen views. libjxl always decodes the full codestream regardless of the requested
 *  size (the target only drives a cheap native resize pass), so one 1280px decode fills BOTH
 *  tiers at the same cost as any other decode — while keeping cache entries tens of KB. */
private class JxlCacheTier(val dirName: String, val side: Int, val jpegQuality: Int)

private val JXL_THUMB_TIER = JxlCacheTier("jxl_thumbs", 512, 82)
private val JXL_FULL_TIER = JxlCacheTier("jxl_previews", 1280, 80)

/**
 * Screen-sized previews of images that are ruinously expensive to decode — measured at ~3 seconds
 * each on a Pixel 9a for the 100-130 MB PNGs that turn up in forwarded chats.
 *
 * The same reasoning as the JXL tiers: the cost has nothing to do with the size you ask for (PNG
 * has to be inflated in full whatever `inSampleSize` says — sampling at 8 measured *slower* than at
 * 4), so it must be paid exactly once and then served from disk forever after.
 */
private val LARGE_PREVIEW_TIER = JxlCacheTier("large_previews", 1600, 88)

/** Budget for [LARGE_PREVIEW_TIER]. Small: entries are ~200 KB and only pathological files qualify. */
private const val LARGE_PREVIEW_CACHE_BYTES = 64L * 1024 * 1024

private fun tierCap(tier: JxlCacheTier): Long = when {
    tier === JXL_THUMB_TIER -> JxlSupport.thumbCacheBytes
    tier === LARGE_PREVIEW_TIER -> LARGE_PREVIEW_CACHE_BYTES
    else -> JxlSupport.fullCacheBytes
}

/**
 * At most two heavyweight originals decode at once. Without this, a handful of multi-second
 * decodes saturate the image pipeline and every other thumbnail in the app queues behind them —
 * which is what made the whole gallery go blank for half a minute after opening one big photo.
 */
private val largeDecodeGate = Semaphore(2)

/** At most this many JXL originals decode at once. libjxl runs a multi-threaded parallel
 *  runner PER decode (threads scale with image size), so a few concurrent decodes already
 *  use the whole CPU — more would just fight each other for cores. */
private const val JXL_DECODE_PERMITS = 3

/** Decode threads run at nice 9: below the UI (so scrolling stays smooth) but still in the
 *  FOREGROUND cgroup. THREAD_PRIORITY_BACKGROUND would demote the decoder — and every worker
 *  thread libjxl spawns from it — onto the little cores only, making decodes several times
 *  slower; this keeps them on the big cores without competing with the interface. */
private const val JXL_DECODE_NICE = 9

/** Whether the first decode of a file checks for animation (see the probe site). */
private const val PROBE_ANIMATION = true
private val jxlDecodeGate = Semaphore(JXL_DECODE_PERMITS)
private val jxlCacheWrites = AtomicInteger()

/** Writes between forced trim sweeps, and the longest a tier can go un-checked. See
 *  `maybeScheduleTrim` — either trigger fires a sweep of BOTH tiers. */
private const val TRIM_EVERY_N_WRITES = 48
private const val TRIM_MIN_INTERVAL_MS = 30_000L
private val lastTrimAt = AtomicLong(0L)

/** Every tier, so a sweep can enforce all of their caps rather than only the one just written. */
private val ALL_TIERS get() = listOf(JXL_THUMB_TIER, JXL_FULL_TIER, LARGE_PREVIEW_TIER)

/**
 * Bring every JPEG XL cache tier back under its cap, oldest entries first.
 *
 * Sweeps both tiers: the previous version only ever trimmed the tier it had just written to, so
 * whichever tier the user's browsing pattern touched less could sit permanently over budget. It
 * also trims down to 3/4 of the cap rather than exactly to it, so a tier at its limit doesn't
 * re-trim on every single subsequent write.
 */
internal fun trimAllTiers(context: Context) {
    for (tier in ALL_TIERS) {
        val dir = File(context.cacheDir, tier.dirName)
        val files = dir.listFiles() ?: continue
        val maxBytes = tierCap(tier)
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) continue
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes * 3 / 4) break
            total -= f.length()
            f.delete()
        }
    }
}

/** Total bytes currently held by the app's persistent JPEG XL caches — the app's only on-disk
 *  image cache. Surfaced in JPEG XL settings so the size is visible rather than a mystery. */
fun jxlCacheSizeBytes(context: Context): Long =
    ALL_TIERS.sumOf { tier ->
        File(context.cacheDir, tier.dirName).listFiles()?.sumOf { it.length() } ?: 0L
    }

/** Delete every persisted JPEG XL thumbnail/preview. Photos simply decode again on next view. */
fun clearJxlCache(context: Context) {
    for (tier in ALL_TIERS) {
        File(context.cacheDir, tier.dirName).listFiles()?.forEach { it.delete() }
    }
}

/** One lock per media id so the grid, the deck prefetch and the background warmer can never
 *  decode the same original twice at the same time — the second caller waits and then reads
 *  the freshly written cache instead. */
private val jxlInFlight = ConcurrentHashMap<String, Mutex>()

/** True while any JXL decode permit is taken. The background cache warmer polls this and
 *  yields, so everything the user is actually looking at always decodes first. */
internal val jxlDecodeBusy: Boolean
    get() = jxlDecodeGate.availablePermits < JXL_DECODE_PERMITS

// JPEG XL signatures: a bare codestream (FF 0A) or the ISO container header.
private val JXL_CONTAINER_MAGIC = byteArrayOf(
    0x00, 0x00, 0x00, 0x0C, 0x4A, 0x58, 0x4C, 0x20, 0x0D, 0x0A, 0x87.toByte(), 0x0A,
)

/**
 * Serves MediaStore images faster than the default pipeline:
 *
 *  - Grid-sized requests go through [ContentResolver.loadThumbnail], i.e. the system's own
 *    persistent thumbnail cache (video frames and downscaled photos come back in milliseconds
 *    instead of being re-decoded from the original on every load), with a hard time budget so
 *    a busy provider can never starve the grid.
 *
 *  - JPEG XL — which nothing system-side can decode — is decoded EXACTLY ONCE per photo, at
 *    native resolution (capped, see [MAX_JXL_DECODE_DIMENSION]): a full decode costs the same
 *    no matter what size you ask for, so decoding twice (once small for a preview, again big
 *    for "HD") would waste the entire second decode. The single result is cached at full size
 *    for every full-screen view AND scaled down once, cheaply, for the grid thumbnail.
 *
 *  - Anything else falls through to the normal stream pipeline unchanged.
 */
class MediaStoreThumbnailFetcher(
    private val context: Context,
    private val data: android.net.Uri,
    private val options: Options,
    private val width: Int,
    private val height: Int,
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        val isThumbnail = maxOf(width, height) <= MAX_THUMBNAIL_DIMENSION
        val tier = if (isThumbnail) JXL_THUMB_TIER else JXL_FULL_TIER
        // 1) Our persistent JXL cache (fastest path for JXL, one file-exists check for others).
        //    Full-size requests for files marked animated skip it — the decoder plays those.
        if (JxlSupport.enabled && (isThumbnail || !animMarker(data.lastPathSegment.orEmpty()).exists())) {
            readCachedJxl(tier)?.let { cached ->
                return ImageFetchResult(cached.asImage(), isSampled = true, dataSource = DataSource.DISK)
            }
        }
        // 2) The system's thumbnail cache — for thumbnail-sized requests only.
        if (isThumbnail) {
            loadSystemThumbnailOrNull()?.let { bitmap ->
                return ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
            }
        }
        // 2b) Ruinously expensive originals. Measured on a Pixel 9a against the real files: a
        //     125 MB / 6000x4000 PNG costs ~3 s to decode NO MATTER what size is asked for, plus
        //     ~3 s more if you parse its header first and up to 2 s just to stat it. That is why
        //     these photos "didn't load" — nothing failed, the card simply sat there for the best
        //     part of ten seconds while its blurred backdrop (a 96 px request served from the
        //     system thumbnail in ~10 ms) showed up immediately.
        //
        //     So: take the dimensions from MediaStore instead of parsing anything, decode at most
        //     twice concurrently, and cache the result so the cost is paid once per photo ever.
        largeOriginalOrNull(isThumbnail)?.let { bitmap ->
            return ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
        }
        // 3) The original file: JXL gets decoded once and cached at BOTH sizes; everything
        //    else streams into the normal decoder pipeline (BitmapFactory, HEIF, video...).
        val stream = context.contentResolver.openInputStream(data)
            ?: error("Unable to open '$data'.")
        val source = stream.source().buffer()
        if (source.isJxl()) {
            // Support switched off: fail fast so the tile settles as an empty placeholder
            // instead of burning seconds of CPU on a decode the user opted out of.
            if (!JxlSupport.enabled) {
                runCatching { source.close() }
                error("JPEG XL support is disabled in settings.")
            }
            var returnedSource = false
            try {
                val id = data.lastPathSegment.orEmpty()
                val lock = jxlInFlight.computeIfAbsent(id) { Mutex() }
                try {
                    lock.withLock {
                        val isAnimated = animMarker(id).exists()
                        if (isAnimated && !isThumbnail) {
                            returnedSource = true
                            return SourceFetchResult(
                                source = ImageSource(source, options.fileSystem),
                                mimeType = "image/jxl",
                                dataSource = DataSource.DISK,
                            )
                        }

                        // Another request may have decoded this photo while we waited.
                        // (Animated files skip the full tier — the decoder animates them.)
                        if (isThumbnail || !isAnimated) {
                            readCachedJxl(tier)?.let {
                                return ImageFetchResult(it.asImage(), isSampled = true, dataSource = DataSource.DISK)
                            }
                        }
                        val bytes = source.readByteArray()
                        // Animated JXL: keep a static first-frame thumbnail for grids, but hand
                        // full-size views the raw stream so AnimatedJxlDecoder plays them. The
                        // probe walks the frame table only, and runs at most once per file —
                        // afterwards either the marker or the cache short-circuits it.
                        val frames = if (PROBE_ANIMATION && !isAnimated) {
                            runCatching { JxlAnimatedImage(bytes).use { it.numberOfFrames } }.getOrDefault(1)
                        } else if (isAnimated) {
                            2
                        } else {
                            1
                        }
                        if (frames > 1) {
                            if (!isAnimated) {
                                runCatching { animMarker(id).apply { parentFile?.mkdirs() }.createNewFile() }
                            }
                            if (!isThumbnail) {
                                returnedSource = true
                                return SourceFetchResult(
                                    source = ImageSource(Buffer().write(bytes), options.fileSystem),
                                    mimeType = "image/jxl",
                                    dataSource = DataSource.DISK,
                                )
                            }
                        }
                        val bitmap = jxlDecodeGate.withPermit {
                            // Once a slow decode has started, always finish it and write the
                            // cache — a tile scrolled out of view would otherwise cancel at
                            // 80% done and pay the full cost again on the way back.
                            withContext(NonCancellable) {
                                // Lowered (but foreground) priority: the UI wins scheduling,
                                // yet libjxl's worker threads keep access to the big cores.
                                val previousPriority = Process.getThreadPriority(Process.myTid())
                                Process.setThreadPriority(JXL_DECODE_NICE)
                                try {
                                    // getSize is a header-only parse (no pixel decode) — cheap,
                                    // and it's what lets us cap the ONE real decode below.
                                    val native = runCatching { JxlCoder.getSize(bytes) }.getOrNull()
                                    val nativeW = native?.width ?: JXL_THUMB_SIDE
                                    val nativeH = native?.height ?: JXL_THUMB_SIDE
                                    
                                    if (isThumbnail) {
                                        // For thumbnails, decode directly to the thumbnail size.
                                        val scale = minOf(JXL_THUMB_SIDE.toFloat() / nativeW, JXL_THUMB_SIDE.toFloat() / nativeH, 1f)
                                        val targetW = (nativeW * scale).toInt().coerceAtLeast(1)
                                        val targetH = (nativeH * scale).toInt().coerceAtLeast(1)
                                        val thumb = JxlCoder.decodeSampled(
                                            bytes, targetW, targetH,
                                            preferredColorConfig = PreferredColorConfig.RGB_565,
                                            scaleMode = ScaleMode.FIT,
                                        )
                                        writeCachedJxl(JXL_THUMB_TIER, thumb)
                                        thumb
                                    } else {
                                        // For full-size previews, decode at preview dimension (JXL_FULL_TIER.side).
                                        val previewSide = JXL_FULL_TIER.side
                                        val scale = minOf(previewSide.toFloat() / nativeW, previewSide.toFloat() / nativeH, 1f)
                                        val targetW = (nativeW * scale).toInt().coerceAtLeast(1)
                                        val targetH = (nativeH * scale).toInt().coerceAtLeast(1)
                                        val full = JxlCoder.decodeSampled(
                                            bytes, targetW, targetH,
                                            preferredColorConfig = PreferredColorConfig.RGBA_8888,
                                            scaleMode = ScaleMode.FIT,
                                        )
                                        writeCachedJxl(JXL_FULL_TIER, full)
                                        val thumb = scaleToFit(full, JXL_THUMB_SIDE)
                                        writeCachedJxl(JXL_THUMB_TIER, thumb)
                                        full
                                    }
                                } finally {
                                    Process.setThreadPriority(previousPriority)
                                }
                            }
                        }
                        return ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
                    }
                } finally {
                    jxlInFlight.remove(id, lock)
                }
            } finally {
                if (!returnedSource) {
                    runCatching { source.close() }
                }
            }
        }
        return SourceFetchResult(
            source = ImageSource(source, options.fileSystem),
            mimeType = context.contentResolver.getType(data),
            dataSource = DataSource.DISK,
        )
    }

    /** [ContentResolver.loadThumbnail] bounded by [SYSTEM_THUMBNAIL_TIMEOUT_MS]. The timeout
     *  (or the request being cancelled, e.g. a fast scroll) fires the [CancellationSignal],
     *  which makes the blocking provider call return immediately instead of queueing. */
    private suspend fun loadSystemThumbnailOrNull(): Bitmap? = systemLoadGate.withPermit {
        withTimeoutOrNull(SYSTEM_THUMBNAIL_TIMEOUT_MS) {
            val signal = CancellationSignal()
            val deferred = async(Dispatchers.IO) {
                try {
                    context.contentResolver.loadThumbnail(data, android.util.Size(width, height), signal)
                } catch (_: Exception) {
                    null
                }
            }
            try {
                deferred.await()
            } catch (e: CancellationException) {
                signal.cancel()
                throw e
            }
        }
    }

    /**
     * Serve an image whose original is too expensive to decode on demand, or null to let the normal
     * pipeline handle it.
     *
     * Qualification is decided entirely from MediaStore's own columns — no header parse, no stat.
     * That matters: measured on device, `inJustDecodeBounds` alone cost ~3 s on these files and
     * `openAssetFileDescriptor().length` up to 2 s, so probing the file to decide whether it is
     * expensive was itself most of the expense.
     */
    private suspend fun largeOriginalOrNull(isThumbnail: Boolean): Bitmap? = withContext(Dispatchers.IO) {
        val info = mediaInfoOrNull() ?: return@withContext null
        if (!info.isExpensive) return@withContext null

        // Already decoded once before: serve the cached preview, scaled if a thumbnail is wanted.
        readCachedJxl(LARGE_PREVIEW_TIER)?.let { cached ->
            return@withContext if (isThumbnail) scaleToFit(cached, maxOf(width, height)) else cached
        }

        largeDecodeGate.withPermit {
            // Another request may have decoded it while we waited for a permit.
            readCachedJxl(LARGE_PREVIEW_TIER)?.let { cached ->
                return@withPermit if (isThumbnail) scaleToFit(cached, maxOf(width, height)) else cached
            }
            val sample = sampleSizeFor(
                width = info.width,
                height = info.height,
                targetWidth = LARGE_PREVIEW_TIER.side,
                targetHeight = LARGE_PREVIEW_TIER.side,
                maxPixels = MAX_LARGE_DECODE_PIXELS,
            )
            val decoded = runCatching {
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(data)?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
            }.getOrNull() ?: return@withPermit null

            // Pay the decode once. Every later view of this photo — card or grid — comes off disk.
            writeCachedJxl(LARGE_PREVIEW_TIER, decoded)
            if (isThumbnail) scaleToFit(decoded, maxOf(width, height)) else decoded
        }
    }

    /** Dimensions and size straight from the MediaStore row: an indexed lookup, no file I/O. */
    private fun mediaInfoOrNull(): MediaInfo? = runCatching {
        context.contentResolver.query(
            data,
            arrayOf(
                MediaStore.Files.FileColumns.WIDTH,
                MediaStore.Files.FileColumns.HEIGHT,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.MIME_TYPE,
            ),
            null, null, null,
        )?.use { c ->
            if (!c.moveToFirst()) return@use null
            MediaInfo(
                width = if (c.isNull(0)) 0 else c.getInt(0),
                height = if (c.isNull(1)) 0 else c.getInt(1),
                sizeBytes = if (c.isNull(2)) 0L else c.getLong(2),
                mimeType = if (c.isNull(3)) null else c.getString(3),
            )
        }
    }.getOrNull()

    private class MediaInfo(
        val width: Int,
        val height: Int,
        val sizeBytes: Long,
        val mimeType: String?,
    ) {
        /**
         * Whether this original is one of the pathological ones. Stills only, and both large on
         * disk and large in pixels — a big-but-small-dimensioned file decodes fine, and a
         * high-resolution JPEG is cheap because JPEG genuinely supports sampled decoding.
         */
        val isExpensive: Boolean
            get() = mimeType != null &&
                mimeType.startsWith("image/") &&
                !mimeType.contains("jxl", ignoreCase = true) &&
                sizeBytes >= LARGE_ORIGINAL_BYTES &&
                width.toLong() * height.toLong() >= LARGE_ORIGINAL_PIXELS
    }

    // --- App-private JXL caches (keyed by MediaStore id; JPEG-compressed) ---

    private fun cacheFile(tier: JxlCacheTier): File? {
        val id = data.lastPathSegment?.takeIf { it.isNotEmpty() } ?: return null
        return File(File(context.cacheDir, tier.dirName), "$id.jpg")
    }

    /** Marker recording that this media id is an ANIMATED JXL (established on first decode). */
    private fun animMarker(id: String): File =
        File(File(context.cacheDir, JXL_FULL_TIER.dirName), "$id.anim")

    private fun readCachedJxl(tier: JxlCacheTier): Bitmap? {
        val file = cacheFile(tier) ?: return null
        if (!file.exists()) return null
        val bitmap = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()
        if (bitmap == null) {
            // Purge corrupt/truncated cache files immediately so they don't permanently
            // degrade performance by failing decodeFile on every subsequent load attempt.
            file.delete()
            return null
        }
        // LRU touch, throttled: no point rewriting the timestamp on every scroll pass.
        val now = System.currentTimeMillis()
        if (now - file.lastModified() > 6 * 60 * 60 * 1000L) file.setLastModified(now)
        return bitmap
    }

    private fun writeCachedJxl(tier: JxlCacheTier, bitmap: Bitmap) {
        val file = cacheFile(tier) ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, tier.jpegQuality, it) }
            tmp.renameTo(file)
            maybeScheduleTrim(context)
        }
    }

    private fun maybeScheduleTrim(context: Context) {
        // Two independent triggers, because either one alone leaves a hole: a write count alone
        // means a long steady run of writes can overshoot badly between checks, and it used to
        // only ever trim the ONE tier just written — so the other could sail past its cap
        // untouched. A time trigger alone misses a fast burst. Whichever fires first wins.
        val writes = jxlCacheWrites.incrementAndGet()
        val now = System.currentTimeMillis()
        val lastTrim = lastTrimAt.get()
        val dueByCount = writes % TRIM_EVERY_N_WRITES == 0
        val dueByTime = now - lastTrim > TRIM_MIN_INTERVAL_MS
        if (!dueByCount && !dueByTime) return
        if (!lastTrimAt.compareAndSet(lastTrim, now)) return
        // Trimming involves O(N) disk stats; do it in the background so it never
        // hitches the scroll when a tier hits its limit.
        fetcherScope.launch { trimAllTiers(context) }
    }

    private fun scaleToFit(bitmap: Bitmap, side: Int): Bitmap {
        val scale = minOf(side.toFloat() / bitmap.width, side.toFloat() / bitmap.height, 1f)
        if (scale >= 1f) return bitmap
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt().coerceAtLeast(1),
            (bitmap.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }

    /** Peeks (without consuming) the first bytes for either JPEG XL signature. */
    private fun BufferedSource.isJxl(): Boolean = runCatching {
        val head = peek().readByteArray(12)
        val bare = head[0] == 0xFF.toByte() && head[1] == 0x0A.toByte()
        bare || head.contentEquals(JXL_CONTAINER_MAGIC)
    }.getOrDefault(false)

    class Factory(private val context: Context) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (data.scheme != ContentResolver.SCHEME_CONTENT) return null
            if (data.authority != MediaStore.AUTHORITY) return null
            val width = (options.size.width as? Dimension.Pixels)?.px ?: return null
            val height = (options.size.height as? Dimension.Pixels)?.px ?: return null
            if (maxOf(width, height) > MAX_HANDLED_DIMENSION) return null
            return MediaStoreThumbnailFetcher(context, android.net.Uri.parse(data.toString()), options, width, height)
        }
    }
}
