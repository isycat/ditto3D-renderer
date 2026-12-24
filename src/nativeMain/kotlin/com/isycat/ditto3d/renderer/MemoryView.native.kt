package com.isycat.ditto3d.renderer

import kotlinx.cinterop.COpaquePointer

public actual class MemoryView(internal val pointer: COpaquePointer, public actual val bytes: Long)
