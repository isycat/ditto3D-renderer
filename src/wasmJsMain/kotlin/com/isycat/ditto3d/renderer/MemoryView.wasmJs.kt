package com.isycat.ditto3d.renderer

/** [array] is a `Uint8Array`, over a WebAssembly library's memory for example. */
public actual class MemoryView(internal val array: JsAny, public actual val bytes: Long)
