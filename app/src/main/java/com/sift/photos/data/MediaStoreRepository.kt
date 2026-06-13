package com.sift.photos.data

import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads images and videos from [MediaStore] and builds trash requests.
 *
 * Deletion uses [MediaStore.createTrashRequest], which on standard read
 * permissions shows a single system confirmation for the whole batch and then
 * moves the items to the recoverable system trash.
 */
class MediaStoreRepository(private val context: Context) {

    suspend fun loadMedia(): List<MediaItem> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            FileColumns._ID,
            FileColumns.DISPLAY_NAME,
            FileColumns.BUCKET_DISPLAY_NAME,
            FileColumns.DATE_ADDED,
            FileColumns.SIZE,
            FileColumns.MEDIA_TYPE,
            FileColumns.DURATION,
        )
        val selection = "${FileColumns.MEDIA_TYPE} = ? OR ${FileColumns.MEDIA_TYPE} = ?"
        val selectionArgs = arrayOf(
            FileColumns.MEDIA_TYPE_IMAGE.toString(),
            FileColumns.MEDIA_TYPE_VIDEO.toString(),
        )
        val sortOrder = "${FileColumns.DATE_ADDED} DESC"

        val items = ArrayList<MediaItem>()
        context.contentResolver
            .query(collection, projection, selection, selectionArgs, sortOrder)
            ?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(FileColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(FileColumns.DISPLAY_NAME)
                val bucketCol = cursor.getColumnIndexOrThrow(FileColumns.BUCKET_DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(FileColumns.DATE_ADDED)
                val sizeCol = cursor.getColumnIndexOrThrow(FileColumns.SIZE)
                val typeCol = cursor.getColumnIndexOrThrow(FileColumns.MEDIA_TYPE)
                val durationCol = cursor.getColumnIndex(FileColumns.DURATION)

                items.ensureCapacity(cursor.count)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val isVideo = cursor.getInt(typeCol) == FileColumns.MEDIA_TYPE_VIDEO
                    val baseUri = if (isVideo) {
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    } else {
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                    }
                    items += MediaItem(
                        id = id,
                        uri = ContentUris.withAppendedId(baseUri, id),
                        displayName = cursor.getString(nameCol) ?: "",
                        bucketName = if (cursor.isNull(bucketCol)) null else cursor.getString(bucketCol),
                        dateAddedSeconds = cursor.getLong(dateCol),
                        sizeBytes = cursor.getLong(sizeCol),
                        isVideo = isVideo,
                        durationMs = if (durationCol >= 0 && !cursor.isNull(durationCol)) {
                            cursor.getLong(durationCol)
                        } else {
                            0L
                        },
                    )
                }
            }
        items
    }

    /**
     * Builds a request to move [uris] to the system trash. The returned
     * [IntentSender] must be launched via an Activity result launcher.
     */
    fun createTrashIntentSender(uris: List<Uri>): IntentSender =
        MediaStore.createTrashRequest(context.contentResolver, uris, true).intentSender
}
