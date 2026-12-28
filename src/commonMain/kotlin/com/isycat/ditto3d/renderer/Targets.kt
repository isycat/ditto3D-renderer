package com.isycat.ditto3d.renderer

/** The textures a frame of one size is drawn through. */
internal class Targets(gpu: Gpu, val width: Int, val height: Int) : AutoCloseable {
    /** Null if a pixel has one sample, which is drawn straight to its destination. */
    val colour = if (gpu.samples > 1) {
        gpu.texture(GpuTextureSpec("colour", width, height, GpuFormat.BGRA8, samples = gpu.samples, target = true, sampled = false))
    } else {
        null
    }
    val depth =
        gpu.texture(GpuTextureSpec("depth", width, height, GpuFormat.DEPTH24, samples = gpu.samples, target = true, sampled = false))
    val outlineMask = gpu.texture(GpuTextureSpec("outline mask", width, height, GpuFormat.R8, target = true))

    private var solid: GpuTexture? = null
    private var bloomed: BloomTargets? = null
    private var layered: LayerTargets? = null

    /** Made for the first frame with a transparent surface. */
    fun layers(gpu: Gpu): LayerTargets = layered ?: LayerTargets(gpu, width, height).also { layered = it }

    /** Made for the first frame in which something glows. */
    fun bloom(gpu: Gpu): BloomTargets = bloomed ?: BloomTargets(gpu, width, height).also { bloomed = it }

    /** The picture so far, for frames that add transparent surfaces or a glow to it. */
    fun behind(gpu: Gpu): GpuTexture =
        solid ?: gpu.texture(GpuTextureSpec("behind", width, height, GpuFormat.BGRA8, target = true)).also { solid = it }

    override fun close() {
        colour?.close()
        solid?.close()
        layered?.close()
        bloomed?.close()
        depth.close()
        outlineMask.close()
    }
}

/** What transparent surfaces are drawn through, besides [Targets]. */
internal class LayerTargets(gpu: Gpu, width: Int, height: Int) : AutoCloseable {
    /** Stands in for the depth of [Targets], which no shader can read. */
    val opaque = depth(gpu, "opaque depth", width, height)

    /** The depths of a layer and of the one before it, in turns. */
    val depths = List(2) { depth(gpu, "layer depth", width, height) }

    /** All layers in one. sRGB numbers, so that 8 bits are enough for light. */
    val light = gpu.texture(GpuTextureSpec("layers", width, height, GpuFormat.BGRA8_SRGB, target = true))

    /** The same with every sample, or null if a pixel has one. */
    val samples = if (gpu.samples > 1) {
        val spec =
            GpuTextureSpec("layer samples", width, height, GpuFormat.BGRA8_SRGB, samples = gpu.samples, target = true, sampled = false)
        gpu.texture(spec)
    } else {
        null
    }

    private fun depth(gpu: Gpu, label: String, width: Int, height: Int) =
        gpu.texture(GpuTextureSpec(label, width, height, GpuFormat.DEPTH24, samples = gpu.samples, target = true))

    override fun close() {
        samples?.close()
        (depths + listOf(opaque, light)).forEach { it.close() }
    }
}
