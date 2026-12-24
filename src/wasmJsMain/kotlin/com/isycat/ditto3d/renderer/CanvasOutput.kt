package com.isycat.ditto3d.renderer

/** Shows pictures in [canvas], an `HTMLCanvasElement` or, in a worker, an `OffscreenCanvas`. */
internal class CanvasOutput(gpu: WebGpu, private val canvas: JsAny) : AutoCloseable {
    private val context = checkNotNull(canvasContext(canvas)) { "The canvas is already used for something else than WebGPU" }

    init {
        configureCanvas(context, gpu.device, GpuFormat.BGRA8.js)
    }

    /** What the next picture is drawn to. The browser shows it once the running task ends. */
    fun view(width: Int, height: Int): GpuView {
        resizeCanvas(canvas, width, height)
        return WebView(currentView(context))
    }

    override fun close(): Unit = unconfigureCanvas(context)
}
