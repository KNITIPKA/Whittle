package com.sift.photos.data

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

/**
 * Reads images and videos from [MediaStore] and builds deletion requests.
 *
 * Deletion uses [MediaStore.createDeleteRequest], which shows a single system
 * confirmation for the whole batch and then permanently removes the items (the
 * same path whether the user deletes one item or the whole marked batch).
 */
class MediaStoreRepository(private val context: Context) {

    /** The live library: every image/video NOT in the system trash. */
    suspend fun loadMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        context.contentResolver
            .query(collection(), PROJECTION, mediaQueryArgs(MediaStore.MATCH_EXCLUDE), null)
            ?.use { it.toMediaItems() }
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

        val items = ArrayList<MediaItem>(count)
        while (moveToNext()) {
            val id = getLong(idCol)
            val isVideo = getInt(typeCol) == FileColumns.MEDIA_TYPE_VIDEO
            val baseUri = if (isVideo) {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            items += MediaItem(
                id = id,
                uri = ContentUris.withAppendedId(baseUri, id),
                displayName = getString(nameCol) ?: "",
                bucketId = if (isNull(bucketIdCol)) 0L else getLong(bucketIdCol),
                bucketName = if (isNull(bucketCol)) null else getString(bucketCol),
                dateAddedSeconds = getLong(dateCol),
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
