package com.whittle.photos.data

internal enum class MediaOpSource { Library, Swipe, SystemTrash }

internal data class MediaOp(
    val type: OpType,
    val items: List<MediaItem>,
    val source: MediaOpSource,
)

/** Serializes MediaStore requests and splits large actions at the platform limit. */
internal class MediaOpQueue {
    private val requests = ArrayDeque<MediaOp>()
    private var offset = 0
    private var active: MediaOp? = null

    val isEmpty: Boolean get() = requests.isEmpty()

    fun enqueue(request: MediaOp) {
        if (request.items.isNotEmpty()) requests.addLast(request)
    }

    fun next(): MediaOp? {
        if (active != null) return null
        val request = requests.firstOrNull() ?: return null
        val size = minOf(MAX_REQUEST_URIS, request.items.size - offset)
        return request.copy(items = request.items.subList(offset, offset + size)).also { active = it }
    }

    /** Returns the unfinished portion if the user cancels or the request fails. */
    fun complete(operation: MediaOp, success: Boolean): List<MediaItem> {
        if (active !== operation) return emptyList()
        active = null
        val request = requests.first()
        val unfinished = if (success) emptyList() else request.items.subList(offset, request.items.size)
        offset += operation.items.size
        if (!success || offset == request.items.size) {
            requests.removeFirst()
            offset = 0
        }
        return unfinished
    }

    private companion object {
        // Android 16 enforces this for apps targeting API 36 or higher.
        const val MAX_REQUEST_URIS = 2_000
    }
}
