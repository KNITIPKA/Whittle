package com.sift.photos.image

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.CancellationSignal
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
import com.awxkee.jxlcoder.JxlCoder
import com.awxkee.jxlcoder.ScaleMode
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import okio.BufferedSource
import okio.buffer
import okio.source

/** Requests at or below this edge length are "thumbnails" (grid cells, covers, the deck's
 *  blurred backdrop); anything larger (full-screen viewers, deck cards) decodes the original. */
private const val MAX_THUMBNAIL_DIMENSION = 640

/** How long the system thumbnail provider gets to answer. Normally it replies in a few ms,
 *  but after bulk restores/deletes MediaProvider can be busy re-generating thumbnails for
 *  many seconds — without this cap every grid tile would sit blank waiting its turn. Past
 *  the cap we decode the original ourselves, which is bounded and fast at grid sizes. */
private const val SYSTEM_THUMBNAIL_TIMEOUT_MS = 400L

/** Longest side of a cached JXL thumbnail — big enough for any grid cell or album cover. */
private const val JXL_THUMB_SIDE = 512
private const val JXL_CACHE_DIR = "jxl_thumbs"
private const val JXL_CACHE_MAX_BYTES = 256L * 1024 * 1024

/** At most this many JXL originals decode at once (each runs mostly on one core). Three keeps
 *  two permits for visible tiles plus one for the background cache warmer, while leaving CPU
 *  for the UI — letting a whole grid decode at once would just make every tile slower. */
private val jxlDecodeGate = Semaphore(3)
private val jxlCacheWrites = AtomicInteger()

// JPEG XL signatures: a bare codestream (FF 0A) or the ISO container header.
private val JXL_CONTAINER_MAGIC = byteArrayOf(
    0x00, 0x00, 0x00, 0x0C, 0x4A, 0x58, 0x4C, 0x20, 0x0D, 0x0A, 0x87.toByte(), 0x0A,
)

/**
 * Serves grid-sized images through [ContentResolver.loadThumbnail] instead of decoding the
 * original file. MediaProvider keeps a persistent on-device thumbnail cache (the same one the
 * system gallery and photo picker use), so:
 *  - video thumbnails come from that cache instead of re-extracting a frame from the video
 *    file on every load — the single slowest image path in the app;
 *  - photo thumbnails skip the full-resolution decode of large JPEG/HEIC originals;
 *  - the cache survives app restarts, so grids are fast from the first scroll of a session
 *    while the app itself still writes nothing to disk.
 *
 * JPEG XL is the exception: the system cannot decode it at all, so JXL grid thumbnails get the
 * same treatment from us — decoded once (scaled, through a small concurrency gate) and kept in
 * an app-private LRU cache, so a JXL-heavy library scrolls as fast as a JPEG one.
 *
 * Full-size requests (the swipe deck, the bin viewer) never match the size gate and keep the
 * original decode path and its quality.
 */
class MediaStoreThumbnailFetcher(
    private val context: Context,
    private val data: android.net.Uri,
    private val options: Options,
    private val width: Int,
    private val height: Int,
) : Fetcher {

    override suspend fun fetch(): FetchResult {
        // 1) Our own persistent JXL thumbnail cache (fastest path for JXL, ~free for others).
        readCachedJxlThumb()?.let { cached ->
            return ImageFetchResult(cached.asImage(), isSampled = true, dataSource = DataSource.DISK)
        }
        // 2) The system's thumbnail cache, with a hard time budget.
        loadSystemThumbnailOrNull()?.let { bitmap ->
            return ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
        }
        // 3) The original file: JXL gets decoded + cached here; everything else (including a
        //    video whose provider was just busy) streams into the normal decoder pipeline.
        val stream = context.contentResolver.openInputStream(data)
            ?: error("Unable to open '$data'.")
        val source = stream.source().buffer()
        if (source.isJxl()) {
            val bytes = source.use { it.readByteArray() }
            val thumb = jxlDecodeGate.withPermit {
                JxlCoder.decodeSampled(bytes, JXL_THUMB_SIDE, JXL_THUMB_SIDE, scaleMode = ScaleMode.FIT)
            }
            writeCachedJxlThumb(thumb)
            return ImageFetchResult(thumb.asImage(), isSampled = true, dataSource = DataSource.DISK)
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

    // --- App-private JXL thumbnail cache (keyed by MediaStore id; JPEG-compressed) ---

    private fun cacheFile(): File? {
        val id = data.lastPathSegment?.takeIf { it.isNotEmpty() } ?: return null
        return File(File(context.cacheDir, JXL_CACHE_DIR), "$id.jpg")
    }

    private fun readCachedJxlThumb(): Bitmap? {
        val file = cacheFile() ?: return null
        if (!file.exists()) return null
        val bitmap = runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()
        if (bitmap != null) file.setLastModified(System.currentTimeMillis()) // LRU touch
        return bitmap
    }

    private fun writeCachedJxlThumb(bitmap: Bitmap) {
        val file = cacheFile() ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            tmp.renameTo(file)
            maybeTrimCache(file.parentFile ?: return)
        }
    }

    /** Every 64th write, evict oldest thumbnails until the cache is back under its cap. */
    private fun maybeTrimCache(dir: File) {
        if (jxlCacheWrites.incrementAndGet() % 64 != 0) return
        val files = dir.listFiles() ?: return
        var total = files.sumOf { it.length() }
        if (total <= JXL_CACHE_MAX_BYTES) return
        for (f in files.sortedBy { it.lastModified() }) {
            if (total <= JXL_CACHE_MAX_BYTES * 3 / 4) break
            total -= f.length()
            f.delete()
        }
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
            if (width > MAX_THUMBNAIL_DIMENSION || height > MAX_THUMBNAIL_DIMENSION) return null
            return MediaStoreThumbnailFetcher(context, android.net.Uri.parse(data.toString()), options, width, height)
        }
    }
}
