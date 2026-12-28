package com.isycat.ditto3d.renderer

/** A [SpotMap] on the GPU, with the heights in red. */
internal class SpotTexture(private val gpu: Gpu) : AutoCloseable {
    private val texture = gpu.texture(GpuTextureSpec("grid spots", SpotMap.SIZE, SpotMap.SIZE, GpuFormat.RGBA16F))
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
        val texels = IntArray(map.heights.size * 2)
        for (i in map.heights.indices) texels[i * 2] = map.heights[i].toHalf()
        gpu.write(texture, 0, texels)
    }

    override fun close(): Unit = texture.close()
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
