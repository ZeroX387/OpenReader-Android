package com.openreader

internal fun mapLegacyImageOffset(
    oldOffset: Int,
    imageBlocks: List<DocumentBlock>
): Int {
    if (oldOffset < 0) return oldOffset
    var insertedBefore = 0
    imageBlocks.asSequence()
        .filter { it.type == DocumentBlockType.IMAGE && it.range.end == it.range.start + 1 }
        .sortedBy { it.range.start }
        .forEach { block ->
            val oldImagePosition = block.range.start - insertedBefore
            if (oldOffset >= oldImagePosition) insertedBefore++
        }
    return oldOffset + insertedBefore
}
