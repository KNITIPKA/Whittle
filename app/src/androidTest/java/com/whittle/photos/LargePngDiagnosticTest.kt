package com.whittle.photos

import android.graphics.BitmapFactory
import android.provider.MediaStore
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.whittle.photos.image.MAX_LARGE_DECODE_PIXELS
import com.whittle.photos.image.sampleSizeFor
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val TAG = "WhittleLargePng"

/**
 * Measures what a very large PNG actually costs on this device.
 *
 * Not an assertion-heavy test — a diagnostic. Two rounds of "obvious" fixes for the
 * 100 MB-photo bug were reasoned from the code and neither worked, so this measures the real
 * numbers against the real files instead of assuming: how long the header parse takes, how long
 * the sampled decode takes, and how big the result is.
 */
@RunWith(AndroidJUnit4::class)
class LargePngDiagnosticTest {

    /** The harness installs and removes the app per run, so grant at test time. */
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        android.Manifest.permission.READ_MEDIA_IMAGES,
        android.Manifest.permission.READ_MEDIA_VIDEO,
    )

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun measureLargeOriginals() {
        val resolver = context.contentResolver
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.SIZE,
        )
        val rows = mutableListOf<Triple<Long, String, Long>>()
        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            "${MediaStore.Images.Media.SIZE} DESC",
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            while (c.moveToNext() && rows.size < 3) {
                rows += Triple(c.getLong(idCol), c.getString(nameCol), c.getLong(sizeCol))
            }
        }

        Log.i(TAG, "=== ${rows.size} largest images ===")

        for ((id, name, size) in rows) {
            val uri = android.content.ContentUris.withAppendedId(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id,
            )
            Log.i(TAG, "--- $name  ${size / 1024 / 1024} MB ---")

            // How long does the asset-length probe take, and does it even report a length?
            val lenStart = System.currentTimeMillis()
            val afdLength = runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            }.getOrNull()
            Log.i(TAG, "  afd.length = $afdLength  (${System.currentTimeMillis() - lenStart} ms)")

            // Header-only parse.
            val boundsStart = System.currentTimeMillis()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            runCatching {
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            }
            Log.i(
                TAG,
                "  bounds = ${bounds.outWidth}x${bounds.outHeight} mime=${bounds.outMimeType} " +
                    "(${System.currentTimeMillis() - boundsStart} ms)",
            )
            if (bounds.outWidth <= 0) continue

            // The two real request shapes: a grid tile and a full-screen card.
            for ((tw, th, what) in listOf(
                Triple(360, 360, "grid"),
                Triple(1080, 2100, "card"),
            )) {
                val sample = sampleSizeFor(
                    bounds.outWidth, bounds.outHeight, tw, th, MAX_LARGE_DECODE_PIXELS,
                )
                val t0 = System.currentTimeMillis()
                val bmp = runCatching {
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                }.getOrNull()
                val ms = System.currentTimeMillis() - t0
                Log.i(
                    TAG,
                    "  $what: sample=$sample -> ${bmp?.width}x${bmp?.height} " +
                        "${(bmp?.byteCount ?: 0) / 1024 / 1024} MB in ${ms} ms" +
                        if (bmp == null) "  *** DECODE RETURNED NULL ***" else "",
                )
                bmp?.recycle()
            }

            // And what MediaProvider's own thumbnail costs — the path the grid tries first.
            val thumbStart = System.currentTimeMillis()
            val thumb = runCatching {
                resolver.loadThumbnail(uri, android.util.Size(360, 360), null)
            }.getOrNull()
            Log.i(
                TAG,
                "  system thumbnail: ${thumb?.width}x${thumb?.height} in " +
                    "${System.currentTimeMillis() - thumbStart} ms" +
                    if (thumb == null) "  *** UNAVAILABLE ***" else "",
            )
        }
        Log.i(TAG, "=== done ===")
    }

    /**
     * The end-to-end check that matters: how long the app's own image pipeline takes to produce a
     * card-sized image for the worst file on the device, cold and then warm.
     *
     * Cold is expected to be seconds — the decode is irreducible. Warm must be fast: that is the
     * whole point of caching it, and it is what stops the card sitting blank every time.
     */
    @Test
    fun measureThroughTheRealPipeline() {
        val resolver = context.contentResolver
        var worst: Pair<Long, String>? = null
        resolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME),
            null, null,
            "${MediaStore.Images.Media.SIZE} DESC",
        )?.use { c ->
            if (c.moveToFirst()) worst = c.getLong(0) to c.getString(1)
        }
        val (id, name) = worst ?: run { Log.i(TAG, "PIPELINE: no images"); return }
        val uri = android.content.ContentUris.withAppendedId(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id,
        )

        // Clear the cached preview so the first pass is genuinely cold.
        com.whittle.photos.image.clearJxlCache(context)

        val loader = coil3.SingletonImageLoader.get(context)
        repeat(2) { pass ->
            val t0 = System.currentTimeMillis()
            val result = kotlinx.coroutines.runBlocking {
                loader.execute(
                    coil3.request.ImageRequest.Builder(context)
                        .data(uri)
                        .size(coil3.size.Size(1080, 2100))
                        .memoryCachePolicy(coil3.request.CachePolicy.DISABLED)
                        .build(),
                )
            }
            val ms = System.currentTimeMillis() - t0
            val label = if (pass == 0) "COLD" else "WARM"
            val ok = result is coil3.request.SuccessResult
            Log.i(TAG, "PIPELINE $label $name: success=$ok in $ms ms")
        }

        // And the preview layer the card now draws underneath, on a cold cache: this is what the
        // user actually looks at while the full decode runs, so it has to be immediate.
        com.whittle.photos.image.clearJxlCache(context)
        val p0 = System.currentTimeMillis()
        val preview = kotlinx.coroutines.runBlocking {
            loader.execute(
                coil3.request.ImageRequest.Builder(context)
                    .data(uri)
                    .size(coil3.size.Size(1024, 1024))
                    .memoryCachePolicy(coil3.request.CachePolicy.DISABLED)
                    .build(),
            )
        }
        Log.i(
            TAG,
            "PIPELINE PREVIEW $name: success=${preview is coil3.request.SuccessResult} " +
                "in ${System.currentTimeMillis() - p0} ms",
        )
    }
}
