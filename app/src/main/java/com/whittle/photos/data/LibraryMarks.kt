package com.whittle.photos.data

data class LibraryMarkIds(
    val marked: Set<Long> = emptySet(),
    val kept: Set<Long> = emptySet(),
    val favorites: Set<Long> = emptySet(),
) {
    companion object {
        val Empty = LibraryMarkIds()
    }
}

internal data class ProjectedLibraryMarks(
    val marked: List<MediaItem>,
    val kept: Set<Long>,
    val favorited: List<MediaItem>,
    val unavailable: LibraryMarkIds,
)

/** Partition saved planning marks against the accessible MediaStore result. */
internal fun projectLibraryMarks(
    media: List<MediaItem>,
    ids: LibraryMarkIds,
    preserveUnavailable: Boolean,
): ProjectedLibraryMarks {
    if (ids == LibraryMarkIds.Empty || media.isEmpty()) {
        return ProjectedLibraryMarks(
            marked = emptyList(),
            kept = emptySet(),
            favorited = emptyList(),
            unavailable = if (preserveUnavailable) ids else LibraryMarkIds.Empty,
        )
    }

    val marked = ArrayList<MediaItem>()
    val kept = HashSet<Long>()
    val favorited = ArrayList<MediaItem>()
    val unavailableMarked = if (preserveUnavailable) HashSet(ids.marked) else null
    val unavailableKept = if (preserveUnavailable) HashSet(ids.kept) else null
    val unavailableFavorites = if (preserveUnavailable) HashSet(ids.favorites) else null
    for (item in media) {
        if (item.id in ids.marked) {
            marked.add(item)
            unavailableMarked?.remove(item.id)
        }
        if (item.id in ids.kept) {
            kept.add(item.id)
            unavailableKept?.remove(item.id)
        }
        if (item.id in ids.favorites) {
            favorited.add(item)
            unavailableFavorites?.remove(item.id)
        }
    }

    return ProjectedLibraryMarks(
        marked = marked,
        kept = kept,
        favorited = favorited,
        unavailable = if (preserveUnavailable) {
            LibraryMarkIds(
                marked = unavailableMarked.orEmpty(),
                kept = unavailableKept.orEmpty(),
                favorites = unavailableFavorites.orEmpty(),
            )
        } else LibraryMarkIds.Empty,
    )
}
