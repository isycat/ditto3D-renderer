package com.isycat.ditto3d.renderer

import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.JAVA_INT

internal actual fun <T> IntArray.view(use: (MemoryView) -> T): T = scoped { use(MemoryView(allocateFrom(JAVA_INT, *this@view))) }

internal actual fun <T> ByteArray.target(use: (PixelTarget) -> T): T = use(PixelTarget(MemorySegment.ofArray(this)))
