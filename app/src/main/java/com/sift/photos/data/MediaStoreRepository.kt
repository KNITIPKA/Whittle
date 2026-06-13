package com.sift.photos.data

import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads images from [MediaStore] and builds trash requests.
 *
 * When the user has granted the MANAGE_MEDIA special permission, the system
 * lets [MediaStore.createTrashRequest] proceed without showing a per-action
 * confirmation dialog — so a whole batch can be trashed silently.
 */
class MediaStoreRepository(private val context: Context) {

    /** Whether this app may manage media without repeated confirmation dialogs. */
    fun canManageMedia(): Boolean = MediaStore.canManageMedia(context)

    suspend fun loadImages(): List<PhotoItem> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.SIZE,
        )
        val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

        val items = ArrayList<PhotoItem>()
        context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
            val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)

            items.ensureCapacity(cursor.count)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                items += PhotoItem(
                    id = id,
                    uri = ContentUris.withAppendedId(collection, id),
                    displayName = cursor.getString(nameCol) ?: "",
                    bucketName = if (cursor.isNull(bucketCol)) null else cursor.getString(bucketCol),
                    dateAddedSeconds = cursor.getLong(dateCol),
                    sizeBytes = cursor.getLong(sizeCol),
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
