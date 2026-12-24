package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.ditto3d_shrink_rows
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.plus
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlin.math.pow
import kotlin.math.roundToInt

/** Computes each level from the next larger one: a texel is the mean of the 2x2 texels it covers. */
internal class NativeLevels(
    private val spec: GpuTextureSpec,
    private val threads: RowThreads,
    private val send: (level: Int, area: Area, image: MemoryView) -> Unit,
) : GpuLevels {
    /** All smaller levels, one after the other. */
    private val texels = UIntArray((1 until spec.levels).sumOf { width(it) * height(it) })

    override fun update(image: MemoryView, areas: List<Area>) {
        if (texels.isEmpty()) return
        texels.usePinned { pinned ->
            var larger = image.pointer.reinterpret<UIntVar>()
            var start = 0
            var changed = areas
            for (level in 1 until spec.levels) {
                val width = width(level)
                val height = height(level)
                val smaller = pinned.addressOf(start)
                changed = changed.map { it.halved(width, height) }.joined()
                for (area in changed) {
                    shrink(larger, smaller, level, area)
                    send(level, area, MemoryView(smaller, width * height * 4L))
                }
                larger = smaller
                start += width * height
            }
        }
    }

    private fun shrink(larger: CPointer<UIntVar>, smaller: CPointer<UIntVar>, level: Int, area: Area) = LIGHT.usePinned { light ->
        COLOUR.usePinned { colour ->
            val isColour = spec.format == GpuFormat.BGRA8_SRGB
            threads.each(area) { top, bottom ->
                ditto3d_shrink_rows(
                    larger,
                    width(level - 1),
                    height(level - 1),
                    smaller,
                    width(level),
                    area.x,
                    area.right,
                    top,
                    bottom,
                    if (isColour) light.addressOf(0) else null,
                    if (isColour) colour.addressOf(0) else null,
                )
            }
        }
    }

    private fun width(level: Int) = (spec.width shr level).coerceAtLeast(1)

    private fun height(level: Int) = (spec.height shr level).coerceAtLeast(1)

    private companion object {
        /** 16 bits of light for each sRGB byte. */
        val LIGHT = UShortArray(256) {
            val c = it / 255f
            ((if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)) * 65535f).roundToInt().toUShort()
        }

        /** The sRGB byte for each 12 bits of light. */
        val COLOUR = UByteArray(4096) {
            val c = (it + 0.5f) / 4096f
            ((if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1 / 2.4f) - 0.055f) * 255f).roundToInt().toUByte()
        }
    }
}
