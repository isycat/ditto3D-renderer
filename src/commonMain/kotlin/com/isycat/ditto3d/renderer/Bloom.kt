package com.isycat.ditto3d.renderer

import kotlin.math.exp

/**
 * The light that a lens spreads around what glows, in [SIZES] sizes. Unreal's standard bloom, which game engines show
 * ditto3D's exports with, has the same sizes, widths and tints.
 */
internal class BloomTargets(gpu: Gpu, width: Int, height: Int) : AutoCloseable {
    /** The largest is half as wide as the picture, and each other one half as wide as the one before it. */
    val levels = List(SIZES) { BloomLevel(gpu, (width shr (it + 1)).coerceAtLeast(1), (height shr (it + 1)).coerceAtLeast(1), it) }

    /** What glows is drawn with several samples into this, and then goes to the first level. */
    val samples = samples(gpu, "glow samples", GpuFormat.RGBA16F)
    val depth = samples(gpu, "glow depth", GpuFormat.DEPTH24)

    private fun samples(gpu: Gpu, label: String, format: GpuFormat) =
        gpu.texture(GpuTextureSpec(label, levels[0].width, levels[0].height, format, samples = SAMPLES, target = true, sampled = false))

    override fun close() {
        samples.close()
        depth.close()
        levels.forEach { it.close() }
    }

    companion object {
        const val SIZES = 6

        /** With one, a line thinner than two pixels would lie between them and lose its glow here and there. */
        const val SAMPLES = 4
    }
}

/** The [index]th size of [BloomTargets]. */
internal class BloomLevel(gpu: Gpu, val width: Int, val height: Int, val index: Int) : AutoCloseable {
    /** First the light itself. In the end that light blurred, and with it that of all smaller sizes. */
    val light = gpu.texture(GpuTextureSpec("glow $index", width, height, GpuFormat.RGBA16F, target = true))

    /** Blurred only from side to side, a step on the way. */
    val across = gpu.texture(GpuTextureSpec("glow across $index", width, height, GpuFormat.RGBA16F, target = true))

    val strength = STRENGTH * TINTS[index] / BloomTargets.SIZES
    val blur = Blur(width * WIDTHS[index] / 2)

    override fun close() {
        light.close()
        across.close()
    }

    private companion object {
        /** How much of the light is spread. Weaker, a glow looks like paint; the screen can't show how bright it is. */
        const val STRENGTH = 2f

        /** How wide each size spreads light, as a share of the picture's width. */
        val WIDTHS = floatArrayOf(0.012f, 0.04f, 0.08f, 0.4f, 1.2f, 2.56f)
        val TINTS = floatArrayOf(0.3465f, 0.138f, 0.1176f, 0.066f, 0.066f, 0.061f)
    }
}

/** A bell curve that ends [radius] texels from its middle, or after [MOST_TEXELS]. */
internal class Blur(radius: Float) {
    /** The weight of the texel in the middle. */
    val middle: Float

    /** For each tap how far away it is and what it weighs. Each lies between two texels and so reads both at once. */
    val taps: FloatArray

    init {
        val reach = radius.coerceAtMost(MOST_TEXELS.toFloat())
        val weights = FloatArray(reach.toInt() + 2) { if (it <= reach) weight(it / reach.coerceAtLeast(1f)) else 0f }
        val sum = weights[0] + 2 * weights.drop(1).sum()
        middle = weights[0] / sum
        taps = FloatArray(reach.toInt().plus(1) / 2 * 2)
        for (i in taps.indices step 2) {
            val near = weights[i + 1]
            val far = weights[i + 2]
            taps[i] = i + 1 + far / (near + far)
            taps[i + 1] = (near + far) / sum
        }
    }

    private fun weight(distance: Float) = exp(-16.7f * distance * distance)

    companion object {
        const val MOST_TEXELS = 31

        /** The numbers in [taps] at most. */
        const val MOST_NUMBERS = 32
    }
}
