package com.isycat.ditto3d.renderer

import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED

/** [segment] is memory outside the Java heap, such as an `Arena`'s or a direct buffer's (`MemorySegment.ofBuffer`). */
public actual class MemoryView(internal val segment: MemorySegment) {
    init {
        require(segment.isNative) { "The GPU cannot read memory on the Java heap" }
    }

    public actual val bytes: Long get() = segment.byteSize()
}

internal actual fun MemoryView.isTransparent(width: Int, area: Area): Boolean = (area.y until area.bottom).any { y ->
    val start = (y.toLong() * width + area.x) * Int.SIZE_BYTES
    var all = -1
    for (x in 0 until area.width) all = all and segment.get(JAVA_INT_UNALIGNED, start + x * Int.SIZE_BYTES)
    all ushr ALPHA_SHIFT != OPAQUE_ALPHA
}

private const val ALPHA_SHIFT = 24
private const val OPAQUE_ALPHA = 0xFF
