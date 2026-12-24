package com.isycat.ditto3d.renderer

import java.lang.foreign.MemorySegment

/** [segment] is memory outside the Java heap, such as an `Arena`'s or a direct buffer's (`MemorySegment.ofBuffer`). */
public actual class MemoryView(internal val segment: MemorySegment) {
    init {
        require(segment.isNative) { "The GPU cannot read memory on the Java heap" }
    }

    public actual val bytes: Long get() = segment.byteSize()
}
