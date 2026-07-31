package com.whittle.photos.data

/** The system MediaStore operations the app can request. */
internal enum class OpType { Delete, Trash, Untrash, Favorite, Unfavorite }

/**
 * Collects swipe-driven MediaStore operations so they can be sent as one request per type instead
 * of one per swipe.
 *
 * Why this exists: every MediaStore change has to go out as an `IntentSender`, which starts
 * MediaProvider's own activity. Even with MANAGE_MEDIA granted — so it never asks the user
 * anything — that activity still appears, and firing one per swipe put a "moving item to trash"
 * panel over the deck in the middle of sorting. Batching means a normal sorting run triggers one
 * request when it settles, not dozens while it's happening.
 *
 * The other half of the win is [enqueue]'s cancellation rule: an operation and its exact inverse
 * annihilate. Undo a swipe before the batch is flushed and the system is never told anything
 * happened at all — no trash request, and no matching restore request either.
 *
 * Not thread-safe: only ever touched from the main thread.
 */
internal class MediaOpBatcher {

    private val batches = LinkedHashMap<OpType, LinkedHashMap<Long, MediaItem>>()

    val isEmpty: Boolean get() = batches.isEmpty()

    /** How many items are queued for [type]. Exposed for tests and diagnostics. */
    fun pendingCount(type: OpType): Int = batches[type]?.size ?: 0

    /**
     * Queue [items] for [type], cancelling out against anything already queued for the inverse
     * operation. Re-queueing the same item for the same op is idempotent (keyed by id).
     */
    fun enqueue(type: OpType, items: List<MediaItem>) {
        if (items.isEmpty()) return
        val inverseType = inverseOf(type)
        val inverse = inverseType?.let { batches[it] }
        val batch = batches.getOrPut(type) { LinkedHashMap() }
        for (item in items) {
            if (inverse != null && inverse.remove(item.id) != null) continue
            batch[item.id] = item
        }
        if (batch.isEmpty()) batches.remove(type)
        if (inverseType != null && inverse != null && inverse.isEmpty()) batches.remove(inverseType)
    }

    /** Take everything queued, leaving the batcher empty. One entry per operation type. */
    fun drain(): List<Pair<OpType, List<MediaItem>>> {
        if (batches.isEmpty()) return emptyList()
        val drained = batches.map { (type, items) -> type to items.values.toList() }
        batches.clear()
        return drained
    }

    private fun inverseOf(type: OpType): OpType? = when (type) {
        OpType.Trash -> OpType.Untrash
        OpType.Untrash -> OpType.Trash
        OpType.Favorite -> OpType.Unfavorite
        OpType.Unfavorite -> OpType.Favorite
        // A permanent delete has no inverse, so it can never be cancelled by a later op.
        OpType.Delete -> null
    }
}
