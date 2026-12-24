package com.isycat.ditto3d.renderer

/** All uniforms of a frame, gathered here and sent at once. Each block starts at a multiple of [BLOCK_BYTES]. */
internal class Uniforms(private val gpu: Gpu) : AutoCloseable {
    private var data = IntArray(0)
    private var next = 0
    private var blocks = 0

    var buffer: GpuBuffer? = null
        private set

    /** Starts a frame of at most [count] blocks. True if [buffer] is a new one, which bindings to the old one do not reach. */
    fun start(count: Int): Boolean {
        blocks = 0
        next = 0
        if (count * BLOCK_INTS <= data.size) return false
        val room = maxOf(count + count / 2, FEWEST_BLOCKS)
        data = IntArray(room * BLOCK_INTS)
        buffer?.close()
        buffer = gpu.buffer("uniforms", room.toLong() * BLOCK_BYTES, GpuBufferUse.UNIFORMS)
        return true
    }

    /** Starts a block and returns where it lies in [buffer]. */
    fun block(): Int {
        next = blocks * BLOCK_INTS
        return blocks++ * BLOCK_BYTES
    }

    fun put(value: Float) {
        data[next++] = value.toRawBits()
    }

    fun put(value: Int) {
        data[next++] = value
    }

    fun put(values: FloatArray, count: Int = values.size) {
        for (i in 0 until count) put(values[i])
    }

    /** A direction or place and a fourth number beside it. */
    fun put(xyz: FloatArray, w: Float) {
        put(xyz, 3)
        put(w)
    }

    fun put(x: Float, y: Float, z: Float, w: Float) {
        put(x)
        put(y)
        put(z)
        put(w)
    }

    fun put(x: Int, y: Int, z: Int, w: Int) {
        put(x)
        put(y)
        put(z)
        put(w)
    }

    fun send() {
        buffer?.let { gpu.write(it, data, blocks * BLOCK_INTS) }
    }

    override fun close() {
        buffer?.close()
    }

    companion object {
        /** What every GPU accepts as the distance between uniforms. */
        const val BLOCK_BYTES = 256
        private const val BLOCK_INTS = BLOCK_BYTES / 4
        private const val FEWEST_BLOCKS = 64
    }
}
