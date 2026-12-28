package com.isycat.ditto3d.renderer

/** The textures a frame of one size is drawn through. */
internal class Targets(gpu: Gpu, val width: Int, val height: Int) : AutoCloseable {
    val glowWidth = (width / GLOW_SCALE).coerceAtLeast(1)
    val glowHeight = (height / GLOW_SCALE).coerceAtLeast(1)

    /** Null if a pixel has one sample, which is drawn straight to its destination. */
    val colour = if (gpu.samples > 1) {
        gpu.texture(GpuTextureSpec("colour", width, height, GpuFormat.BGRA8, samples = gpu.samples, target = true, sampled = false))
    } else {
        null
    }
    val depth =
        gpu.texture(GpuTextureSpec("depth", width, height, GpuFormat.DEPTH24, samples = gpu.samples, target = true, sampled = false))
    val outlineMask = gpu.texture(GpuTextureSpec("outline mask", width, height, GpuFormat.R8, target = true))

    /** The light that surfaces give off, as it is. */
    val emitted = gpu.texture(GpuTextureSpec("emitted", glowWidth, glowHeight, GpuFormat.RGBA16F, target = true))

    /** The same light blurred. [blurredAcross] is a step on the way to it. */
    val glow = gpu.texture(GpuTextureSpec("glow", glowWidth, glowHeight, GpuFormat.RGBA16F, target = true))
    val blurredAcross = gpu.texture(GpuTextureSpec("blurred across", glowWidth, glowHeight, GpuFormat.RGBA16F, target = true))
    val glowDepth =
        gpu.texture(GpuTextureSpec("glow depth", glowWidth, glowHeight, GpuFormat.DEPTH24, target = true, sampled = false))

    private var layered: LayerTargets? = null

    /** Made for the first frame with a transparent surface. */
    fun layers(gpu: Gpu): LayerTargets = layered ?: LayerTargets(gpu, width, height).also { layered = it }

    override fun close() {
        colour?.close()
        layered?.close()
        listOf(depth, outlineMask, emitted, glow, blurredAcross, glowDepth).forEach { it.close() }
    }

    private companion object {
        const val GLOW_SCALE = 4
    }
}

/** What transparent surfaces are drawn through, besides [Targets]. */
internal class LayerTargets(gpu: Gpu, width: Int, height: Int) : AutoCloseable {
    /** Stands in for the depth of [Targets], which no shader can read. */
    val opaque = depth(gpu, "opaque depth", width, height)

    /** The depths of a layer and of the one before it, in turns. */
    val depths = List(2) { depth(gpu, "layer depth", width, height) }

    /** The picture without the transparent surfaces. */
    val behind = gpu.texture(GpuTextureSpec("behind", width, height, GpuFormat.BGRA8, target = true))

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
        (depths + listOf(opaque, behind, light)).forEach { it.close() }
    }
}
