package com.isycat.ditto3d.renderer

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SpotMapTest {
    @Test
    fun aSpotOnItsOwnKeepsItsSizeAndFallsEvenly() {
        val map = mapOf(3f, -2f, 8f)
        map.forPlaces { at, x, z ->
            val away = hypot(x - 3f, z + 2f)
            assertEquals(away, map.distances[at] * map.texel, 1e-3f)
            if (away <= 8f) assertEquals(1 - away / 8, map.heights[at], 1e-3f)
            if (away > 8f) assertTrue(map.heights[at] <= 0f)
        }
    }

    @Test
    fun gapsBetweenNearSpotsAreFilledAndTheSpotsStayWhatTheyWere() {
        val touching = mapOf(-8f, 0f, 8f, 8f, 0f, 8f)
        assertTrue(touching.height(0f, 0f) > 0.1f, "where they touch")
        assertTrue(touching.height(0f, 1.5f) > 0f, "beside where they touch")
        assertEquals(0f, touching.height(-16f, 0f), 0.03f)
        val near = mapOf(-9f, 0f, 8f, 9f, 0f, 8f)
        assertTrue(near.height(0f, 0f) > 0f)
        val apart = mapOf(-13f, 0f, 8f, 13f, 0f, 8f)
        assertTrue(apart.height(0f, 0f) < 0f)
    }

    @Test
    fun manySpotsInOnePlaceAreNoLargerThanOne() {
        val one = mapOf(1f, 1f, 4f)
        val many = SpotMap().apply { update(FloatArray(300) { if (it % 3 == 2) 4f else 1f }) }
        one.heights.indices.forEach { assertTrue(abs(maxOf(one.heights[it], 0f) - maxOf(many.heights[it], 0f)) < 0.02f) }
    }

    @Test
    fun theOrderOfTheSpotsDoesNotMatter() {
        val spots = scattered(40)
        val turned = spots.toList().chunked(3).reversed().flatten().toFloatArray()
        assertContentEquals(SpotMap().apply { update(spots) }.heights, SpotMap().apply { update(turned) }.heights)
    }

    @Test
    fun aMovedSpotChangesOnlyWhatIsAroundItAndLeavesNoTrace() {
        val spots = scattered(100)
        val map = SpotMap().apply { update(spots) }
        val heights = map.heights.copyOf()
        val distances = map.distances.copyOf()
        val before = map.blocksDone
        val moved = spots.copyOf().also { it[150] += 1.5f }
        assertTrue(map.update(moved))
        assertTrue(map.blocksDone - before < 40, "${map.blocksDone - before} blocks")
        assertFalse(heights.contentEquals(map.heights))
        assertExact(map, moved)
        map.update(spots)
        assertContentEquals(heights, map.heights)
        assertContentEquals(distances, map.distances)
        map.update(spots.copyOf(150))
        assertExact(map, spots.copyOf(150))
    }

    @Test
    fun nothingIsDoneForTheSameSpots() {
        val spots = scattered(10)
        val map = SpotMap().apply { update(spots) }
        val done = map.blocksDone
        assertFalse(map.update(spots.copyOf()))
        assertEquals(done, map.blocksDone)
    }

    @Test
    fun halvesHoldWhatWasGiven() {
        for ((value, bits) in listOf(0f to 0, 1f to 0x3C00, -0.25f to 0xB400, 181.5f to 0x59AC, 1e-9f to 0, 1e9f to 0x7BFF)) {
            assertEquals(bits, value.toHalf(), "$value")
        }
    }

    private fun assertExact(map: SpotMap, spots: FloatArray) = map.forPlaces { at, x, z ->
        var nearest = Float.MAX_VALUE
        var highest = -Float.MAX_VALUE
        for (i in spots.indices step 3) {
            val away = hypot(x - spots[i], z - spots[i + 1])
            nearest = minOf(nearest, away)
            highest = maxOf(highest, 1 - away / maxOf(spots[i + 2], 3 * map.texel))
        }
        assertEquals(nearest, map.distances[at] * map.texel, 1e-2f)
        assertTrue(map.heights[at] >= highest - 1e-3f)
    }

    private fun mapOf(vararg spots: Float) = SpotMap().apply { update(spots) }

    private fun scattered(count: Int) = FloatArray(count * 3) {
        val at = it / 3
        when (it % 3) {
            0 -> at * 37 % 101 - 50f
            1 -> at * 53 % 97 - 48f
            else -> 3f + at % 5
        }
    }

    private inline fun SpotMap.forPlaces(check: (at: Int, x: Float, z: Float) -> Unit) {
        for (at in heights.indices) {
            check(at, left + (at % SpotMap.SIZE + 0.5f) * texel, top + (at / SpotMap.SIZE + 0.5f) * texel)
        }
    }

    private fun SpotMap.height(x: Float, z: Float): Float =
        heights[((z - top) / texel).toInt() * SpotMap.SIZE + ((x - left) / texel).toInt()]
}
