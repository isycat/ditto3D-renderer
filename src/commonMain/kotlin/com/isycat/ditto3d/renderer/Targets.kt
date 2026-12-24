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

    override fun close() {
        colour?.close()
        listOf(depth, outlineMask, emitted, glow, blurredAcross, glowDepth).forEach { it.close() }
    }

    private companion object {
        const val GLOW_SCALE = 4
    }
}
