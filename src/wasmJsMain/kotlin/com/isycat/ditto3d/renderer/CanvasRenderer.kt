package com.isycat.ditto3d.renderer

/**
 * A renderer on the browser's WebGPU, in a page or a worker, or null if the browser has none. Edges are [smooth] at the cost
 * of four samples a pixel.
 */
public suspend fun Renderer.Companion.open(smooth: Boolean = true): Renderer? = webGpu(if (smooth) 4 else 1)?.let(::Renderer)

/** Like [Renderer.updateTexture] with only the texels of [areas], one area after the other without gaps. */
public fun Renderer.updateTexture(id: Long, areas: List<Area>, texels: MemoryView): Unit =
    textures.update(id, areas, texels.isTransparent()) { (gpu as WebGpu).writePacked(it, areas, texels) }

/** Waits until the GPU has drawn everything so far. */
public suspend fun Renderer.finish() {
    promised(workDone((gpu as WebGpu).device.queue))
}

/** Shows frames in [canvas], an `HTMLCanvasElement` or an `OffscreenCanvas`, whose size it sets to the frame's. */
public class CanvasRenderer(private val renderer: Renderer, canvas: JsAny) : AutoCloseable {
    private val output = CanvasOutput(renderer.gpu as WebGpu, canvas)

    public fun render(frame: Frame, draws: List<MeshDraw>, overlays: Overlays): Unit =
        // A canvas without an area makes the browser drop the whole frame, and with it the smaller levels of new textures.
        renderer.draw(frame, draws, overlays, output.view(frame.width.coerceAtLeast(1), frame.height.coerceAtLeast(1)))

    override fun close(): Unit = output.close()
}
