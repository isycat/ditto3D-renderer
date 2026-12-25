package com.isycat.ditto3d.renderer

/** A [SpotMap] on the GPU: the heights in red and the distances in green, with smaller levels for a smoother look at the distances. */
internal class SpotTexture(private val gpu: Gpu) : AutoCloseable {
    private val texture =
        gpu.texture(GpuTextureSpec("grid spots", SpotMap.SIZE, SpotMap.SIZE, GpuFormat.RGBA16F, levels = LEVELS))
    private var last: FloatArray? = null

    val view: GpuView get() = texture.view
    val map = SpotMap()

    /** How often the spots were worked out anew, and not kept from the frame before. */
    var updates = 0
        private set

    fun update(spots: GridSpots) {
        if (spots.circles === last) return
        last = spots.circles
        if (!map.update(spots.circles)) return
        updates++
        var distances = map.distances
        for (level in 0 until LEVELS) {
            val size = SpotMap.SIZE shr level
            if (level > 0) distances = halved(distances, size)
            val texels = IntArray(size * size * 2)
            for (i in distances.indices) {
                val height = if (level == 0) map.heights[i] else 0f
                texels[i * 2] = height.toHalf() or (distances[i].toHalf() shl 16)
            }
            gpu.write(texture, level, texels)
        }
    }

    private fun halved(values: FloatArray, size: Int) = FloatArray(size * size) {
        val at = it / size * 4 * size + it % size * 2
        (values[at] + values[at + 1] + values[at + size * 2] + values[at + size * 2 + 1]) / 4
    }

    override fun close(): Unit = texture.close()

    companion object {
        /** The shader knows this too. */
        const val LEVELS = 5
    }
}

/** The bits of the nearest 16 bit float that is not farther from 0. What is too small for one is 0. */
internal fun Float.toHalf(): Int {
    val bits = toRawBits()
    val sign = bits ushr 16 and 0x8000
    val rest = (bits and 0x7FFFFFFF) - (112 shl 23)
    return when {
        rest < 1 shl 23 -> sign
        rest >= 31 shl 23 -> sign or 0x7BFF
        else -> sign or (rest ushr 13)
    }
}
