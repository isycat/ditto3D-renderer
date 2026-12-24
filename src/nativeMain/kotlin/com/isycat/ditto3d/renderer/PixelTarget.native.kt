package com.isycat.ditto3d.renderer

import kotlinx.cinterop.COpaquePointer

public actual class PixelTarget(internal val pointer: COpaquePointer, internal actual val bytes: Long)
