package com.isycat.ditto3d.renderer

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.JAVA_INT_UNALIGNED
import java.lang.foreign.ValueLayout.JAVA_LONG_UNALIGNED
import java.lang.ref.Reference
import java.util.stream.IntStream
import kotlin.math.pow
import kotlin.math.roundToInt

/** Computes each level from the next larger one: a texel is the mean of the 2x2 texels it covers. */
internal class JvmLevels(private val spec: GpuTextureSpec, private val send: (level: Int, area: Area, image: MemoryView) -> Unit) :
    GpuLevels {
    /** The smaller levels. The garbage collector frees them with this object. */
    private val levels = Arena.ofAuto().let { arena ->
        (1 until spec.levels).map { MemoryView(arena.allocate(width(it) * height(it) * TEXEL_BYTES, TEXEL_BYTES)) }
    }

    override fun update(image: MemoryView, areas: List<Area>) {
        var larger = image
        var changed = areas
        for (level in 1 until spec.levels) {
            val smaller = levels[level - 1]
            changed = changed.map { it.halved(width(level), height(level)) }.joined()
            for (area in changed) {
                shrink(larger.segment, smaller.segment, level, area)
                send(level, area, smaller)
            }
            larger = smaller
        }
        Reference.reachabilityFence(image)
    }

    private fun shrink(larger: MemorySegment, smaller: MemorySegment, level: Int, area: Area) {
        val rows = Rows(
            larger.forAnyThread(),
            width(level - 1),
            height(level - 1),
            smaller,
            width(level),
            spec.format.srgb,
        )
        val parts = (area.texels / TEXELS_WORTH_A_THREAD).coerceAtMost(minOf(THREADS, area.height).toLong()).toInt()
        if (parts < 2) return rows.shrink(area.x, area.right, area.y, area.bottom)

        fun row(part: Int) = area.y + (area.height.toLong() * part / parts).toInt()
        IntStream.range(0, parts).parallel().forEach { rows.shrink(area.x, area.right, row(it), row(it + 1)) }
    }

    /** The app's memory may belong to the thread that called, which waits here while others read it. */
    private fun MemorySegment.forAnyThread() = MemorySegment.ofAddress(address()).reinterpret(byteSize())

    private fun width(level: Int) = (spec.width shr level).coerceAtLeast(1)

    private fun height(level: Int) = (spec.height shr level).coerceAtLeast(1)

    private companion object {
        const val TEXEL_BYTES = 4L
        const val TEXELS_WORTH_A_THREAD = 1L shl 16
        val THREADS = Runtime.getRuntime().availableProcessors().coerceIn(1, 8)
    }
}

/** The same means as `ditto3d_shrink_rows` in wgpu.def, which the native targets use. */
private class Rows(
    private val larger: MemorySegment,
    private val largerWidth: Int,
    private val largerHeight: Int,
    private val smaller: MemorySegment,
    private val width: Int,
    private val isColour: Boolean,
) {
    fun shrink(left: Int, right: Int, top: Int, bottom: Int) {
        for (y in top until bottom) {
            val first = minOf(2 * y, largerHeight - 1)
            val above = first.toLong() * largerWidth * 4
            val below = minOf(first + 1, largerHeight - 1).toLong() * largerWidth * 4
            val into = y.toLong() * width * 4
            val pairs = minOf(right, largerWidth / 2)
            if (isColour) light(above, below, into, left, pairs) else numbers(above, below, into, left, pairs)
            for (x in maxOf(left, pairs) until right) edge(above, below, into, x)
        }
    }

    private fun numbers(above: Long, below: Long, into: Long, start: Int, end: Int) {
        for (x in start until end) {
            val a = larger.get(JAVA_LONG_UNALIGNED, above + x * 8L)
            val b = larger.get(JAVA_LONG_UNALIGNED, below + x * 8L)
            smaller.set(JAVA_INT_UNALIGNED, into + x * 4L, meanOfNumbers(a, b))
        }
    }

    private fun light(above: Long, below: Long, into: Long, start: Int, end: Int) {
        for (x in start until end) {
            val a = larger.get(JAVA_LONG_UNALIGNED, above + x * 8L)
            val b = larger.get(JAVA_LONG_UNALIGNED, below + x * 8L)
            smaller.set(JAVA_INT_UNALIGNED, into + x * 4L, meanOfLight(a, b))
        }
    }

    /** The last column of a level whose larger one is an odd number of texels or only one wide. */
    private fun edge(above: Long, below: Long, into: Long, x: Int) {
        val l = minOf(2 * x, largerWidth - 1) * 4L
        val r = minOf(2 * x + 1, largerWidth - 1) * 4L
        val a = pair(larger.get(JAVA_INT_UNALIGNED, above + l), larger.get(JAVA_INT_UNALIGNED, above + r))
        val b = pair(larger.get(JAVA_INT_UNALIGNED, below + l), larger.get(JAVA_INT_UNALIGNED, below + r))
        smaller.set(JAVA_INT_UNALIGNED, into + x * 4L, if (isColour) meanOfLight(a, b) else meanOfNumbers(a, b))
    }

    private fun pair(left: Int, right: Int): Long = (left.toLong() and 0xFFFFFFFFL) or (right.toLong() shl 32)

    /** [above] and [below] are two texels each. Every other byte is summed at once, in 16 bits of its own. */
    private fun meanOfNumbers(above: Long, below: Long): Int {
        val low = (above and BYTES) + (below and BYTES)
        val high = ((above ushr 8) and BYTES) + ((below ushr 8) and BYTES)
        val lowSum = low.toInt() + (low ushr 32).toInt() + HALVES
        val highSum = high.toInt() + (high ushr 32).toInt() + HALVES
        return ((lowSum ushr 2) and 0x00FF00FF) or (((highSum ushr 2) and 0x00FF00FF) shl 8)
    }

    private fun meanOfLight(above: Long, below: Long): Int {
        val a = above.toInt()
        val b = (above ushr 32).toInt()
        if (above == below && a == b) return a
        val c = below.toInt()
        val d = (below ushr 32).toInt()
        val alpha = ((a ushr 24) + (b ushr 24) + (c ushr 24) + (d ushr 24) + 2) ushr 2
        return (alpha shl 24) or (channel(a, b, c, d, 16) shl 16) or (channel(a, b, c, d, 8) shl 8) or channel(a, b, c, d, 0)
    }

    private fun channel(a: Int, b: Int, c: Int, d: Int, shift: Int): Int {
        val light = LIGHT
        val sum =
            light[(a ushr shift) and 255] + light[(b ushr shift) and 255] + light[(c ushr shift) and 255] + light[(d ushr shift) and 255]
        return COLOUR[sum ushr 6]
    }

    private companion object {
        const val BYTES = 0x00FF00FF00FF00FFL
        const val HALVES = 0x00020002

        /** 16 bits of light for each sRGB byte. */
        val LIGHT = IntArray(256) {
            val c = it / 255f
            ((if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)) * 65535f).roundToInt()
        }

        /** The sRGB byte for each 12 bits of light. */
        val COLOUR = IntArray(4096) {
            val c = (it + 0.5f) / 4096f
            ((if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1 / 2.4f) - 0.055f) * 255f).roundToInt()
        }
    }
}
