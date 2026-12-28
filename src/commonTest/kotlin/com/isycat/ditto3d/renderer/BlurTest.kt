package com.isycat.ditto3d.renderer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BlurTest {
    @Test
    fun theWeightsAddUpToOne() {
        for (radius in listOf(0f, 0.4f, 1f, 1.5f, 5.76f, 9.6f, 24f, 31f, 200f)) {
            val blur = Blur(radius)
            val sum = blur.middle + 2 * (1 until blur.taps.size step 2).sumOf { blur.taps[it].toDouble() }
            assertTrue(abs(sum - 1) < 1e-5, "$sum with a radius of $radius")
        }
    }

    @Test
    fun aWideBlurFitsTheUniforms() {
        assertEquals(Blur.MOST_NUMBERS, Blur(500f).taps.size)
        assertEquals(0, Blur(0.5f).taps.size)
    }

    @Test
    fun eachTapLiesBetweenItsTwoTexels() {
        val taps = Blur(9.6f).taps
        for (i in taps.indices step 2) assertTrue(taps[i] >= i + 1 && taps[i] < i + 2, "${taps[i]} for tap $i")
    }
}
