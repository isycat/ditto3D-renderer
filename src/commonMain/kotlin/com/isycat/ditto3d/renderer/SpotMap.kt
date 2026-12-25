package com.isycat.ditto3d.renderer

import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * What a [Grid]'s spots look like from above, in [SIZE] by [SIZE] texels that lie still on the ground. The camera has
 * no part in it, so it changes only with the spots.
 *
 * Every texel holds two numbers. [heights] is 1 in the middle of a spot, 0 on its edge and falls evenly in between, with
 * the gaps between near spots filled. [distances] counts the texels to the middle of the nearest spot.
 */
internal class SpotMap {
    val heights = FloatArray(TEXELS)
    val distances = FloatArray(TEXELS)

    /** Where the first texel starts on the ground, and how wide a texel is. */
    var left = 0f
        private set
    var top = 0f
        private set
    var texel = 0f
        private set

    /** How many blocks were worked out so far. */
    var blocksDone = 0L
        private set

    private var spots = FloatArray(0)

    /** The spots by themselves, before gaps are filled, as 1 less the share of the radius. */
    private val slopes = FloatArray(TEXELS)
    private val owners = IntArray(TEXELS)
    private val filled = FloatArray(TEXELS)

    private val steepest = FloatArray(BLOCKS)
    private val farthest = FloatArray(BLOCKS)
    private val outdated = BooleanArray(BLOCKS)
    private val refilled = BooleanArray(BLOCKS)

    private val middles = Cones()
    private val sides = Cones()
    private val shores = Cones()

    /** Takes over [new], three numbers a spot: the middle along X and Z, and the radius. False if they are the same as before. */
    fun update(new: FloatArray): Boolean {
        val old = spots
        if (new.contentEquals(old)) return false
        spots = new.copyOf()
        val moved = fit()
        gather()
        if (moved || old.isEmpty()) outdated.fill(true) else findOutdated(old)
        middles.lowest(outdated, distances, null)
        sides.lowest(outdated, slopes, owners)
        blocksDone += outdated.count { it }
        summarise()
        fillGaps()
        return true
    }

    /** Lays the map around all spots. It stays where it is as long as they fit and do not get lost in it. True if it moved. */
    private fun fit(): Boolean {
        var x0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        var z0 = Float.MAX_VALUE
        var z1 = -Float.MAX_VALUE
        for (i in spots.indices step SPOT) {
            val reach = spots[i + 2] * (1 + GAP)
            x0 = minOf(x0, spots[i] - reach)
            x1 = maxOf(x1, spots[i] + reach)
            z0 = minOf(z0, spots[i + 1] - reach)
            z1 = maxOf(z1, spots[i + 1] + reach)
        }
        val needed = maxOf(x1 - x0, z1 - z0, LEAST_SIDE)
        val side = texel * SIZE
        val edge = texel * 2
        val fits = x0 >= left + edge && x1 <= left + side - edge && z0 >= top + edge && z1 <= top + side - edge
        if (fits && side <= needed * MOST_ROOM) return false
        texel = needed * ROOM / SIZE
        left = (x0 + x1 - texel * SIZE) / 2
        top = (z0 + z1 - texel * SIZE) / 2
        return true
    }

    private fun gather() {
        middles.clear()
        sides.clear()
        for (i in spots.indices step SPOT) {
            val x = across(spots[i], left)
            val y = across(spots[i + 1], top)
            middles.add(x, y, 1f, 0f)
            sides.add(x, y, 1 / radius(spots[i + 2]), 0f)
        }
    }

    private fun across(place: Float, start: Float) = (place - start) / texel - HALF

    /** In texels. A spot too small for the map is drawn as the smallest that is not. */
    private fun radius(radius: Float) = maxOf(radius / texel, LEAST_RADIUS)

    /** Finds the blocks in which a spot that came, went or changed is or was the nearest or the highest somewhere. */
    private fun findOutdated(old: FloatArray) {
        outdated.fill(false)
        for (i in 0 until maxOf(old.size, spots.size) step SPOT) {
            val same = i < old.size && i < spots.size && (0 until SPOT).all { old[i + it] == spots[i + it] }
            if (!same) {
                markOutdated(old, i)
                markOutdated(spots, i)
            }
        }
    }

    private fun markOutdated(from: FloatArray, at: Int) {
        if (at >= from.size) return
        val x = across(from[at], left)
        val y = across(from[at + 1], top)
        val slope = 1 / radius(from[at + 2])
        for (block in 0 until BLOCKS) {
            val nearest = distance(x - middleX(block), y - middleY(block)) - BLOCK_REACH
            if (nearest <= farthest[block] || nearest * slope <= steepest[block]) outdated[block] = true
        }
    }

    private fun summarise() {
        for (block in 0 until BLOCKS) {
            if (!outdated[block]) continue
            var steep = 0f
            var far = 0f
            forTexels(block) {
                steep = maxOf(steep, slopes[it])
                far = maxOf(far, distances[it])
            }
            steepest[block] = steep
            farthest[block] = far
        }
    }

    /**
     * Grows all spots by [GAP] of their radius and shrinks what that makes by as much. A spot on its own is then what it
     * was, but what was too narrow to stay open between spots is filled, however many there are and in whatever order.
     */
    private fun fillGaps() {
        findRefilled()
        for (block in 0 until BLOCKS) {
            if (!refilled[block]) continue
            var canChange = false
            forTexels(block) {
                heights[it] = 1 - slopes[it]
                if (slopes[it] > HALF && !isOutside(it)) canChange = true
            }
            refilled[block] = canChange
        }
        if (spots.size == SPOT) return
        findShores()
        shores.lowest(refilled, filled, null)
        for (block in 0 until BLOCKS) {
            if (refilled[block]) forTexels(block) { if (!isOutside(it)) heights[it] = maxOf(heights[it], filled[it]) }
        }
    }

    /** A gap's filling depends on what is around it, but not on more than half a spot away: there the grid is whole anyway. */
    private fun findRefilled() {
        var widest = LEAST_RADIUS
        for (i in spots.indices step SPOT) widest = maxOf(widest, radius(spots[i + 2]))
        val reach = ceil(widest * (HALF + GAP) / BLOCK).toInt() + 1
        refilled.fill(false)
        for (block in 0 until BLOCKS) {
            if (!outdated[block]) continue
            for (y in maxOf(block / ACROSS - reach, 0)..minOf(block / ACROSS + reach, ACROSS - 1)) {
                val row = y * ACROSS
                refilled.fill(true, row + maxOf(block % ACROSS - reach, 0), row + minOf(block % ACROSS + reach, ACROSS - 1) + 1)
            }
        }
    }

    /** The first texels outside of the grown spots. */
    private fun findShores() {
        shores.clear()
        for (y in 1 until SIZE - 1) {
            for (x in 1 until SIZE - 1) {
                val at = y * SIZE + x
                if (isOutside(at) && NEIGHBOURS.any { !isOutside(at + it) }) {
                    shores.add(x.toFloat(), y.toFloat(), sides.slope(owners[at]), 1 - slopes[at])
                }
            }
        }
    }

    private fun isOutside(texel: Int) = slopes[texel] > 1 + GAP

    companion object {
        const val SIZE = 128

        /** The numbers of a spot. */
        const val SPOT = 3
        private const val TEXELS = SIZE * SIZE
        private const val HALF = 0.5f

        /** How much of its radius a spot is grown by to find gaps. */
        private const val GAP = 0.25f
        private const val LEAST_RADIUS = 3f
        private const val LEAST_SIDE = 1e-3f

        /** How much wider than needed a new map is, and how much wider one may get before it is laid anew. */
        private const val ROOM = 1.3f
        private const val MOST_ROOM = 3f
        private val NEIGHBOURS = intArrayOf(-1, 1, -SIZE, SIZE)
    }
}

private const val BLOCK = 8
private const val ACROSS = SpotMap.SIZE / BLOCK
private const val BLOCKS = ACROSS * ACROSS

/** From the middle of a block to the middle of its texels in the corners. */
private const val BLOCK_REACH = 4.95f

private fun middleX(block: Int) = block % ACROSS * BLOCK + (BLOCK - 1) / 2f

private fun middleY(block: Int) = block / ACROSS * BLOCK + (BLOCK - 1) / 2f

private fun distance(x: Float, y: Float) = sqrt(x * x + y * y)

private inline fun forTexels(block: Int, use: (Int) -> Unit) {
    val start = block / ACROSS * BLOCK * SpotMap.SIZE + block % ACROSS * BLOCK
    for (row in start until start + BLOCK * SpotMap.SIZE step SpotMap.SIZE) for (at in row until row + BLOCK) use(at)
}

/** Upright cones, each with the place and the height of its tip and with its slope. Places are in texels. */
private class Cones {
    private var numbers = FloatArray(0)
    private var count = 0
    private var near = IntArray(0)

    fun clear() {
        count = 0
    }

    fun add(x: Float, y: Float, slope: Float, height: Float) {
        val at = count++ * NUMBERS
        if (at == numbers.size) numbers = numbers.copyOf(maxOf(at * 2, FEWEST * NUMBERS))
        numbers[at] = x
        numbers[at + 1] = y
        numbers[at + 2] = slope
        numbers[at + 3] = height
    }

    fun slope(cone: Int) = numbers[cone * NUMBERS + 2]

    /** Writes the height of the lowest cone over every texel of [blocks] into [into], and which one it is into [which]. */
    fun lowest(blocks: BooleanArray, into: FloatArray, which: IntArray?) {
        if (near.size < count) near = IntArray(numbers.size / NUMBERS)
        for (block in blocks.indices) {
            if (!blocks[block]) continue
            val found = findNear(block)
            forTexels(block) { texel ->
                val x = (texel % SpotMap.SIZE).toFloat()
                val y = (texel / SpotMap.SIZE).toFloat()
                var lowest = Float.MAX_VALUE
                var owner = 0
                for (i in 0 until found) {
                    val height = height(near[i], x, y, 0f)
                    if (height < lowest) {
                        lowest = height
                        owner = near[i]
                    }
                }
                into[texel] = lowest
                which?.set(texel, owner)
            }
        }
    }

    /** Gathers the cones that can be the lowest somewhere in [block], so that its texels need not look at all of them. */
    private fun findNear(block: Int): Int {
        val x = middleX(block)
        val y = middleY(block)
        var enough = Float.MAX_VALUE
        for (cone in 0 until count) enough = minOf(enough, height(cone, x, y, BLOCK_REACH))
        var found = 0
        for (cone in 0 until count) if (height(cone, x, y, -BLOCK_REACH) <= enough) near[found++] = cone
        return found
    }

    private fun height(cone: Int, x: Float, y: Float, farther: Float): Float {
        val at = cone * NUMBERS
        return (distance(numbers[at] - x, numbers[at + 1] - y) + farther) * numbers[at + 2] + numbers[at + 3]
    }

    private companion object {
        const val NUMBERS = 4
        const val FEWEST = 16
    }
}
