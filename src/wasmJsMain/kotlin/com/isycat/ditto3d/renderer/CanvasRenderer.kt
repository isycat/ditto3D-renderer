package com.isycat.ditto3d.renderer

/** A renderer on the browser's WebGPU, in a page or a worker, or null if the browser has none. */
public suspend fun Renderer.Companion.open(): Renderer? = webGpu()?.let(::Renderer)

/** Shows frames in [canvas], an `HTMLCanvasElement` or an `OffscreenCanvas`, whose size it sets to the frame's. */
public class CanvasRenderer(private val renderer: Renderer, canvas: JsAny) : AutoCloseable {
    private val output = CanvasOutput(renderer.gpu as WebGpu, canvas)

    public fun render(frame: Frame, draws: List<MeshDraw>, overlays: Overlays): Unit =
        renderer.draw(frame, draws, overlays, output.view(frame.width, frame.height))

    override fun close(): Unit = output.close()
}
