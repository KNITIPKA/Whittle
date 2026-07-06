package com.sift.photos.image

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
import okio.Buffer
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.NonCancellable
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
private const val MAX_THUMBNAIL_DIMENSION = 640

/** How long the system thumbnail provider gets to answer. Normally it replies in a few ms,
 *  but after bulk restores/deletes MediaProvider can be busy re-generating thumbnails for
 *  many seconds — without this cap every grid tile would sit blank waiting its turn. Past
 *  the cap we decode the original ourselves, which is bounded and fast at grid sizes. */
private const val SYSTEM_THUMBNAIL_TIMEOUT_MS = 400L

/**
 * Safety ceiling on the "full" decode's long side, matching [PlatformImageDecoder]'s cap for
 * HEIF/AVIF. libjxl's "sampled" decode is a misnomer: it ALWAYS decodes the whole codestream
 * at native resolution first and only downscales afterwards (confirmed straight from
 * jxl-coder's native source — DecodeJpegXlOneShot runs unconditionally, RescaleImage is a
 * separate post-pass). So there is no such thing as a "cheap small decode": every decode of a
 * photo costs the same regardless of the target size. The one real optimization is therefore
 * to decode EVERY photo EXACTLY ONCE — at up to this cap — and derive every smaller size
 * (the grid thumbnail) from that single result with ordinary, cheap Bitmap scaling.
 */
private const val MAX_JXL_DECODE_DIMENSION = 4096

/** The two JXL cache tiers: a small fixed-size grid thumbnail, and the single full decode
 *  (native resolution, capped) that every full-screen view and every thumbnail is derived
 *  from. JPEG q80/82 keeps entries compact without visible loss at these display sizes. */
private class JxlCacheTier(val dirName: String, val jpegQuality: Int)

private val JXL_THUMB_TIER = JxlCacheTier("jxl_thumbs", 82)
private val JXL_FULL_TIER = JxlCacheTier("jxl_previews", 80)
private const val JXL_THUMB_SIDE = 512

private fun tierCap(tier: JxlCacheTier): Long =
    if (tier === JXL_THUMB_TIER) JxlSupport.thumbCacheBytes else JxlSupport.fullCacheBytes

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
            try {
                val id = data.lastPathSegment.orEmpty()
                val lock = jxlInFlight.computeIfAbsent(id) { Mutex() }
                try {
                    lock.withLock {
                        // Another request may have decoded this photo while we waited.
                        // (Animated files skip the full tier — the decoder animates them.)
                        if (isThumbnail || !animMarker(id).exists()) {
                            readCachedJxl(tier)?.let {
                                return ImageFetchResult(it.asImage(), isSampled = true, dataSource = DataSource.DISK)
                            }
                        }
                        val bytes = source.readByteArray()
                        // Animated JXL: keep a static first-frame thumbnail for grids, but hand
                        // full-size views the raw stream so AnimatedJxlDecoder plays them. The
                        // probe walks the frame table only, and runs at most once per file —
                        // afterwards either the marker or the cache short-circuits it.
                        val frames = if (PROBE_ANIMATION) {
                            runCatching { JxlAnimatedImage(bytes).use { it.numberOfFrames } }.getOrDefault(1)
                        } else {
                            1
                        }
                        if (frames > 1) {
                            runCatching { animMarker(id).apply { parentFile?.mkdirs() }.createNewFile() }
                            if (!isThumbnail) {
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
                                    val targetW = (native?.width ?: MAX_JXL_DECODE_DIMENSION)
                                        .coerceAtMost(MAX_JXL_DECODE_DIMENSION)
                                    val targetH = (native?.height ?: MAX_JXL_DECODE_DIMENSION)
                                        .coerceAtMost(MAX_JXL_DECODE_DIMENSION)
                                    // The one and only decode of this photo's pixels. Explicit
                                    // RGBA_8888 (not DEFAULT) skips the extra HDR/colour-space
                                    // detection work the native decoder does when asked to
                                    // "figure out the best format itself".
                                    val full = JxlCoder.decodeSampled(
                                        bytes, targetW, targetH,
                                        preferredColorConfig = PreferredColorConfig.RGBA_8888,
                                        scaleMode = ScaleMode.FIT,
                                    )
                                    writeCachedJxl(JXL_FULL_TIER, full)
                                    val thumb = scaleToFit(full, JXL_THUMB_SIDE)
                                    writeCachedJxl(JXL_THUMB_TIER, thumb)
                                    if (isThumbnail) thumb else full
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
                runCatching { source.close() }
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
    private suspend fun loadSystemThumbnailOrNull(): Bitmap? =
        withTimeoutOrNull(SYSTEM_THUMBNAIL_TIMEOUT_MS) {
            val signal = CancellationSignal()
            suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation { signal.cancel() }
                val result = try {
                    context.contentResolver.loadThumbnail(data, android.util.Size(width, height), signal)
                } catch (_: Exception) {
                    null
                }
                // Resuming an already-cancelled continuation is a no-op, so this is safe
                // even when the timeout has just fired.
                cont.resume(result)
            }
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
        // LRU touch, throttled: no point rewriting the timestamp on every scroll pass.
        val now = System.currentTimeMillis()
        if (bitmap != null && now - file.lastModified() > 6 * 60 * 60 * 1000L) file.setLastModified(now)
        return bitmap
    }

    private fun writeCachedJxl(tier: JxlCacheTier, bitmap: Bitmap) {
        val file = cacheFile(tier) ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, tier.jpegQuality, it) }
            tmp.renameTo(file)
            maybeTrimCache(file.parentFile ?: return, tierCap(tier))
        }
    }

    /** Every 64th write, evict oldest entries until the tier is back under its cap. */
    private fun maybeTrimCache(dir: File, maxBytes: Long) {
        if (jxlCacheWrites.incrementAndGet() % 64 != 0) return
        val files = dir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes * 3 / 4) break
            total -= f.length()
            f.delete()
        }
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
            return MediaStoreThumbnailFetcher(context, android.net.Uri.parse(data.toString()), options, width, height)
        }
    }
}
