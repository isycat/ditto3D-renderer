package com.isycat.ditto3d.renderer

import java.lang.foreign.MemorySegment

/** [segment] can be on the Java heap, such as `MemorySegment.ofArray(pixels)`, or outside it. */
public actual class PixelTarget(internal val segment: MemorySegment) {
    internal actual val bytes: Long get() = segment.byteSize()
}
