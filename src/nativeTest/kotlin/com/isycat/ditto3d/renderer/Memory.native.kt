package com.isycat.ditto3d.renderer

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned

internal actual fun <T> IntArray.view(use: (MemoryView) -> T): T = usePinned { use(MemoryView(it.addressOf(0), size * 4L)) }

internal actual fun <T> ByteArray.target(use: (PixelTarget) -> T): T = usePinned { use(PixelTarget(it.addressOf(0), size.toLong())) }
