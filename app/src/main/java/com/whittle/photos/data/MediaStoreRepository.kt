package com.whittle.photos.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Camera-style "yyyyMMdd_HHmmss" or "yyyyMMdd-HHmmss" timestamp (IMG_/VID_/PANO_/Screenshot_
 *  prefixes, "_HDR"/"~2" suffixes, WhatsApp's trailing "-WA0001" — all outside the match). */
private val FULL_TIMESTAMP_IN_NAME = Regex("""(?<!\d)(\d{4})(\d{2})(\d{2})[_-](\d{2})(\d{2})(\d{2})(?!\d)""")

/** Date-only filename stamp, e.g. WhatsApp's "IMG-20210427-WA0001". */
private val DATE_ONLY_IN_NAME = Regex("""(?<!\d)(\d{4})(\d{2})(\d{2})(?!\d)""")

/**
 * Best-effort capture date parsed out of a camera-style filename. Returns null when the name
 * has no plausible date, so callers fall back to another source (MediaStore's own DATE_ADDED).
 */
internal fun parseDateFromFilename(name: String): Long? {
    val base = name.substringBeforeLast('.')
    val maxYear = LocalDate.now().year + 1
    fun plausible(year: Int, month: Int, day: Int) =
        year in 1995..maxYear && month in 1..12 && day in 1..31

    FULL_TIMESTAMP_IN_NAME.find(base)?.let { m ->
        val g = m.groupValues
        val (year, month, day) = Triple(g[1].toInt(), g[2].toInt(), g[3].toInt())
        if (plausible(year, month, day)) {
            runCatching {
                LocalDateTime.of(year, month, day, g[4].toInt(), g[5].toInt(), g[6].toInt())
                    .atZone(ZoneId.systemDefault()).toEpochSecond()
            }.getOrNull()?.let { return it }
        }
    }
    DATE_ONLY_IN_NAME.find(base)?.let { m ->
        val g = m.groupValues
        val (year, month, day) = Triple(g[1].toInt(), g[2].toInt(), g[3].toInt())
        if (plausible(year, month, day)) {
            runCatching {
                LocalDate.of(year, month, day).atStartOfDay(ZoneId.systemDefault()).toEpochSecond()
            }.getOrNull()?.let { return it }
        }
    }
    return null
}

/**
 * Reads images and videos from [MediaStore] and builds deletion requests.
 *
 * Deletion uses [MediaStore.createDeleteRequest], which shows a single system
 * confirmation for the whole batch and then permanently removes the items (the
 * same path whether the user deletes one item or the whole marked batch).
 */
class MediaStoreRepository(private val context: Context) {

    /** The live library: every image/video NOT in the system trash, newest first by the
     *  best-known date (see [MediaItem.dateSeconds] — MediaStore sorts by DATE_ADDED, which
     *  can be badly wrong for files just copied onto the device, so we re-sort after resolving
     *  each item's real date). */
    suspend fun loadMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        context.contentResolver
            .query(collection(), PROJECTION, mediaQueryArgs(MediaStore.MATCH_EXCLUDE), null)
            ?.use { it.toMediaItems() }
            ?.sortedByDescending { it.dateSeconds }
            ?: emptyList()
    }

    /** Only the items currently in the system trash (Whittle Full's bin view). Needs MANAGE_MEDIA. */
    suspend fun loadTrashed(): List<MediaItem> = withContext(Dispatchers.IO) {
        context.contentResolver
            .query(collection(), PROJECTION, mediaQueryArgs(MediaStore.MATCH_ONLY), null)
            ?.use { it.toMediaItems() }
            ?: emptyList()
    }

    private fun collection(): Uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)

    /** Query args: images+videos, newest first, with the given trashed-match mode. */
    private fun mediaQueryArgs(matchTrashed: Int): Bundle = Bundle().apply {
        putString(
            ContentResolver.QUERY_ARG_SQL_SELECTION,
            "${FileColumns.MEDIA_TYPE} = ? OR ${FileColumns.MEDIA_TYPE} = ?",
        )
        putStringArray(
            ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
            arrayOf(FileColumns.MEDIA_TYPE_IMAGE.toString(), FileColumns.MEDIA_TYPE_VIDEO.toString()),
        )
        putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${FileColumns.DATE_ADDED} DESC")
        putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, matchTrashed)
    }

    private fun Cursor.toMediaItems(): List<MediaItem> {
        val idCol = getColumnIndexOrThrow(FileColumns._ID)
        val nameCol = getColumnIndexOrThrow(FileColumns.DISPLAY_NAME)
        val bucketIdCol = getColumnIndexOrThrow(FileColumns.BUCKET_ID)
        val bucketCol = getColumnIndexOrThrow(FileColumns.BUCKET_DISPLAY_NAME)
        val dateCol = getColumnIndexOrThrow(FileColumns.DATE_ADDED)
        val sizeCol = getColumnIndexOrThrow(FileColumns.SIZE)
        val typeCol = getColumnIndexOrThrow(FileColumns.MEDIA_TYPE)
        val durationCol = getColumnIndex(FileColumns.DURATION)
        val expiresCol = getColumnIndex(FileColumns.DATE_EXPIRES)
        val takenCol = getColumnIndex(FileColumns.DATE_TAKEN)

        val items = ArrayList<MediaItem>(count)
        while (moveToNext()) {
            val id = getLong(idCol)
            val isVideo = getInt(typeCol) == FileColumns.MEDIA_TYPE_VIDEO
            val baseUri = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val name = getString(nameCol) ?: ""
            val dateAdded = getLong(dateCol)
            // DATE_TAKEN is milliseconds (unlike every other MediaStore date column, which is
            // seconds). It comes from EXIF via the platform's scanner — never populated for
            // JPEG XL, since nothing on the platform can read JXL metadata at all.
            val dateTakenSeconds = if (takenCol >= 0 && !isNull(takenCol)) getLong(takenCol) / 1000 else 0L
            val resolvedDate = when {
                dateTakenSeconds > 0 -> dateTakenSeconds
                else -> parseDateFromFilename(name) ?: dateAdded
            }
            items += MediaItem(
                id = id,
                uri = ContentUris.withAppendedId(baseUri, id),
                displayName = name,
                bucketId = if (isNull(bucketIdCol)) 0L else getLong(bucketIdCol),
                bucketName = if (isNull(bucketCol)) null else getString(bucketCol),
                dateSeconds = resolvedDate,
                sizeBytes = getLong(sizeCol),
                isVideo = isVideo,
                durationMs = if (durationCol >= 0 && !isNull(durationCol)) getLong(durationCol) else 0L,
                dateExpiresSeconds = if (expiresCol >= 0 && !isNull(expiresCol)) getLong(expiresCol) else 0L,
            )
        }
        return items
    }

    private companion object {
        val PROJECTION = arrayOf(
            FileColumns._ID,
            FileColumns.DISPLAY_NAME,
            FileColumns.BUCKET_ID,
            FileColumns.BUCKET_DISPLAY_NAME,
            FileColumns.DATE_ADDED,
            FileColumns.SIZE,
            FileColumns.MEDIA_TYPE,
            FileColumns.DURATION,
            FileColumns.DATE_EXPIRES,
            FileColumns.DATE_TAKEN,
        )
    }

    /**
     * Builds a request to permanently delete [uris]. The returned [IntentSender] must be
     * launched via an Activity result launcher; the system shows one confirmation dialog.
     */
    fun createDeleteIntentSender(uris: List<Uri>): IntentSender =
        MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender

    /**
     * Builds a request to move [uris] to the system trash — recoverable for ~30 days from the
     * gallery's/Files' trash — instead of deleting them outright. Shows one system confirmation,
     * like the delete request. Trashed items drop out of normal [MediaStore] queries, so the app
     * treats them as removed afterwards (the same as a delete).
     */
    /** Move [uris] to the system trash ([trashed] = true) or restore them from it (false). */
    fun createTrashIntentSender(uris: List<Uri>, trashed: Boolean = true): IntentSender =
        MediaStore.createTrashRequest(context.contentResolver, uris, trashed).intentSender

    /**
     * Whether the user has granted the "Media management" special access (MANAGE_MEDIA). When
     * true, [createFavoriteIntentSender] completes silently (no per-action system dialog), which
     * is what lets a swipe-up favourite a photo in the system gallery without interrupting the
     * sorting flow. Delete/trash never rely on this.
     */
    fun canManageMedia(): Boolean = MediaStore.canManageMedia(context)

    /**
     * Builds a request to set/clear the system gallery favourite flag (IS_FAVORITE) on [uris].
     * With MANAGE_MEDIA granted the launched request resolves silently; without it the system
     * shows its own confirmation dialog.
     */
    fun createFavoriteIntentSender(uris: List<Uri>, favorite: Boolean): IntentSender =
        MediaStore.createFavoriteRequest(context.contentResolver, uris, favorite).intentSender
}
