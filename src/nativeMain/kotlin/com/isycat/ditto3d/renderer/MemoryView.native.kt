package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.ditto3d_is_transparent
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.reinterpret

public actual class MemoryView(internal val pointer: COpaquePointer, public actual val bytes: Long)

internal actual fun MemoryView.isTransparent(width: Int, area: Area): Boolean =
    ditto3d_is_transparent(pointer.reinterpret(), width, area.x, area.y, area.width, area.height) != 0
