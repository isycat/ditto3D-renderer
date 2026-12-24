package com.isycat.ditto3d.renderer

internal class OverlayLayers(gpu: Gpu, pipelines: Pipelines) : AutoCloseable {
    private class Layer(
        val pipeline: GpuPipeline,
        val buffer: OverlayBuffer,
        val onTop: Boolean,
        val vertices: (Overlays) -> OverlayVertices,
    )

    private val layers = listOf(
        Layer(pipelines.triangles, OverlayBuffer(gpu, "triangles", VertexLayout.LINE), false, Overlays::triangles),
        Layer(pipelines.planes, OverlayBuffer(gpu, "planes", VertexLayout.PLANE), false, Overlays::planes),
        Layer(pipelines.lines, OverlayBuffer(gpu, "lines", VertexLayout.LINE), false, Overlays::lines),
        Layer(pipelines.points, OverlayBuffer(gpu, "points", VertexLayout.POINT), false, Overlays::points),
        Layer(pipelines.topLines, OverlayBuffer(gpu, "top lines", VertexLayout.LINE), true, Overlays::topLines),
        Layer(pipelines.topPoints, OverlayBuffer(gpu, "top points", VertexLayout.POINT), true, Overlays::topPoints),
    )

    val sentBytes: Long get() = layers.sumOf { it.buffer.sentBytes }

    fun update(overlays: Overlays) {
        for (layer in layers) layer.buffer.update(layer.vertices(overlays))
    }

    fun draw(pass: GpuPass, bindings: GpuBindings, uniforms: Int, topUniforms: Int) {
        for (layer in layers) {
            val buffer = layer.buffer.buffer?.takeIf { layer.buffer.vertexCount > 0 } ?: continue
            pass.pipeline(layer.pipeline)
            pass.bindings(bindings, if (layer.onTop) topUniforms else uniforms)
            pass.vertices(buffer)
            pass.draw(layer.buffer.vertexCount)
        }
    }

    override fun close(): Unit = layers.forEach { it.buffer.close() }
}
