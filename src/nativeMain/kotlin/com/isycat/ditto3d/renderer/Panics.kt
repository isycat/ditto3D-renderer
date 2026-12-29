package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.useContents
import kotlin.concurrent.Volatile

private object Panics {
    @Volatile
    var told: (String) -> Unit = {}
}

/**
 * Has [told] called when WebGPU's library fails in a way that ends the program: on the thread where that happens, before it
 * ends. Such an end passes every crash handler on Windows, so this is the only moment to write a report. Errors that a
 * program can go on after are told to its renderer instead.
 */
public fun Renderer.Companion.onPanic(told: (String) -> Unit) {
    Panics.told = told
    wgpuSetLogCallback(staticCFunction { _, message, _ -> onLogged(message.useContents { text() }) }, null)
    wgpuSetLogLevel(WGPULogLevel_Error)
}

/** Ends the program with a panic of WebGPU's library, to check that it is reported. */
public fun Renderer.Companion.panicOnPurpose() {
    // The library's own hook is set as its first instance is made.
    wgpuInstanceRelease(wgpuCreateInstance(null))
    wgpuBufferGetSize(null)
}

private fun onLogged(text: String) {
    // Nothing may be thrown through the library.
    if (text.startsWith("panicked at")) runCatching { Panics.told(text) }
}
