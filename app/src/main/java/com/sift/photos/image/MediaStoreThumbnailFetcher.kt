package com.sift.photos.image

import android.content.ContentResolver
import android.content.Context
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
import okio.buffer
import okio.source

/** Requests at or below this edge length are "thumbnails" (grid cells, covers, the deck's
 *  blurred backdrop); anything larger (full-screen viewers, deck cards) decodes the original. */
private const val MAX_THUMBNAIL_DIMENSION = 640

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
 * Full-size requests (the swipe deck, the bin viewer) never match the size gate and keep the
 * original decode path and its quality. If the provider can't produce a thumbnail (rare —
 * e.g. a just-deleted or corrupt file), we fall back to the normal content-stream pipeline.
 */
class MediaStoreThumbnailFetcher(
    private val context: Context,
    private val data: android.net.Uri,
    private val options: Options,
    private val width: Int,
    private val height: Int,
) : Fetcher {

    override suspend fun fetch(): FetchResult = try {
        val bitmap = context.contentResolver.loadThumbnail(data, android.util.Size(width, height), null)
        ImageFetchResult(bitmap.asImage(), isSampled = true, dataSource = DataSource.DISK)
    } catch (_: Exception) {
        val stream = context.contentResolver.openInputStream(data)
            ?: error("Unable to open '$data'.")
        SourceFetchResult(
            source = ImageSource(stream.source().buffer(), options.fileSystem),
            mimeType = context.contentResolver.getType(data),
            dataSource = DataSource.DISK,
        )
    }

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
