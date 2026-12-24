package com.isycat.ditto3d.renderer

/** A rectangle of texels. [x] and [y] count from the top left. */
public data class Area(val x: Int, val y: Int, val width: Int, val height: Int) {
    internal val right: Int get() = x + width
    internal val bottom: Int get() = y + height

    internal operator fun plus(other: Area): Area {
        val left = minOf(x, other.x)
        val top = minOf(y, other.y)
        return Area(left, top, maxOf(right, other.right) - left, maxOf(bottom, other.bottom) - top)
    }

    internal val texels: Long get() = width.toLong() * height

    /** The texels of a level that is half as large and [width] by [height] texels, that this area has a part in. */
    internal fun halved(width: Int, height: Int): Area {
        val left = (x / 2).coerceAtMost(width - 1)
        val top = (y / 2).coerceAtMost(height - 1)
        val right = ((right - 1) / 2).coerceAtMost(width - 1) + 1
        val bottom = ((bottom - 1) / 2).coerceAtMost(height - 1) + 1
        return Area(left, top, right - left, bottom - top)
    }
}

/** One area around all of them where that is small or covers little else, and otherwise the areas as they are. */
internal fun List<Area>.joined(): List<Area> {
    if (size < 2) return this
    val around = reduce(Area::plus)
    return if (around.texels <= SMALL_AREA || around.texels * 2 <= sumOf { it.texels } * 3) listOf(around) else this
}

private const val SMALL_AREA = 4096
