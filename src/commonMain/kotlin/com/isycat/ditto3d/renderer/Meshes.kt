package com.isycat.ditto3d.renderer

/** The meshes on the GPU, by the app's ids. */
internal class Meshes(private val gpu: Gpu) : AutoCloseable {
    private val entries = HashMap<Long, MeshEntry>()

    /** Goes up whenever what a mesh looks like may have changed. */
    var version = 0L
        private set

    var sentBytes = 0L
        private set

    operator fun get(id: Long): MeshEntry? = entries[id]

    fun set(id: Long, data: MeshData, headroom: Boolean = false) {
        if (data.vertexCount == 0 || data.indexCount == 0) return remove(id)
        version++
        val vertexBytes = data.vertexCount.toLong() * MeshData.VERTEX_BYTES
        val indexBytes = data.indexCount.toLong() * MeshData.INDEX_BYTES
        val kept = entries[id]?.takeIf { it.fits(vertexBytes, indexBytes) }
        val entry = kept ?: MeshEntry(
            gpu.buffer("vertices", if (headroom) withHeadroom(vertexBytes) else vertexBytes, GpuBufferUse.VERTICES),
            gpu.buffer("indices", if (headroom) withHeadroom(indexBytes) else indexBytes, GpuBufferUse.INDICES),
        )
        if (kept == null) entries.put(id, entry)?.close()
        entry.runs = data.runs
        send(entry.vertices, 0, data.vertices, vertexBytes)
        send(entry.indices, 0, data.indices, indexBytes)
    }

    fun update(id: Long, data: MeshData, change: MeshChange) {
        val vertexBytes = data.vertexCount.toLong() * MeshData.VERTEX_BYTES
        val indexBytes = data.indexCount.toLong() * MeshData.INDEX_BYTES
        val entry = entries[id]?.takeIf { data.indexCount > 0 && it.fits(vertexBytes, indexBytes) }
            ?: return set(id, data, headroom = true)
        version++
        entry.runs = data.runs
        send(entry.vertices, data.vertices, data.vertexCount, change.vertices, MeshData.VERTEX_BYTES)
        send(entry.indices, data.indices, data.indexCount, change.indices, MeshData.INDEX_BYTES)
    }

    fun updateVertices(id: Long, vertices: MemoryView, ranges: List<IntRange>) {
        val entry = requireNotNull(entries[id]) { "There is no mesh $id" }
        version++
        val count = minOf(vertices.bytes, entry.vertices.bytes) / MeshData.VERTEX_BYTES
        send(entry.vertices, vertices, count.toInt(), ranges, MeshData.VERTEX_BYTES)
    }

    fun replaceVertices(id: Long, first: Int, vertices: MemoryView) {
        val entry = requireNotNull(entries[id]) { "There is no mesh $id" }
        val start = first.toLong() * MeshData.VERTEX_BYTES
        require(first >= 0 && start + vertices.bytes <= entry.vertices.bytes) { "Mesh $id does not have that many vertices" }
        version++
        gpu.write(entry.vertices, start, vertices, 0, vertices.bytes)
        sentBytes += vertices.bytes
    }

    fun remove(id: Long) {
        entries.remove(id)?.close()
        version++
    }

    private fun send(buffer: GpuBuffer, data: MemoryView, count: Int, ranges: List<IntRange>, stride: Int) {
        for (range in ranges) {
            val first = range.first.coerceIn(0, count)
            val end = (range.last + 1).coerceIn(first, count)
            if (end > first) send(buffer, first.toLong() * stride, data, (end - first).toLong() * stride)
        }
    }

    private fun send(buffer: GpuBuffer, offset: Long, data: MemoryView, bytes: Long) {
        gpu.write(buffer, offset, data, offset, bytes)
        sentBytes += bytes
    }

    override fun close(): Unit = entries.values.forEach { it.close() }

    /** Room for a mesh that grows by a few triangles at a time, so that it does not need new buffers each time. */
    private fun withHeadroom(bytes: Long): Long = (bytes + maxOf(bytes / 4, LEAST_HEADROOM)) / 4 * 4

    private companion object {
        const val LEAST_HEADROOM = 64L * 1024
    }
}

internal class MeshEntry(val vertices: GpuBuffer, val indices: GpuBuffer) : AutoCloseable {
    var runs: List<MaterialRun> = emptyList()

    fun fits(vertexBytes: Long, indexBytes: Long): Boolean = vertexBytes <= vertices.bytes && indexBytes <= indices.bytes

    override fun close() {
        vertices.close()
        indices.close()
    }
}
