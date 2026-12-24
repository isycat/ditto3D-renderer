package com.isycat.ditto3d.renderer

/** One kind of overlay vertices on the GPU. */
internal class OverlayBuffer(private val gpu: Gpu, private val label: String, private val layout: VertexLayout) : AutoCloseable {
    private var version = 0L
    private var bytes = 0L

    var buffer: GpuBuffer? = null
        private set

    var sentBytes = 0L
        private set

    val vertexCount: Int get() = (bytes / layout.stride).toInt()

    fun update(vertices: OverlayVertices) {
        val unchanged = vertices.version != 0L && vertices.version == version && vertices.bytes == bytes
        if (unchanged) return
        version = vertices.version
        bytes = vertices.bytes
        if (bytes == 0L) return
        sentBytes += bytes
        val target = buffer?.takeIf { it.bytes >= bytes } ?: grow()
        if (vertices.memory != null) gpu.write(target, 0, vertices.memory, 0, bytes) else vertices.floats?.let { gpu.write(target, it) }
    }

    private fun grow(): GpuBuffer {
        buffer?.close()
        val room = maxOf(bytes.takeHighestOneBit().let { if (it == bytes) it else it * 2 }, LEAST_BYTES)
        return gpu.buffer(label, room, GpuBufferUse.VERTICES).also { buffer = it }
    }

    override fun close() {
        buffer?.close()
    }

    private companion object {
        const val LEAST_BYTES = 4096L
    }
}
