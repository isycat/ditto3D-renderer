package com.isycat.ditto3d.renderer

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BackgroundGlowTest {
    @Test
    fun theLightFadesEvenlyFromItsMiddleToItsEdge() = withRenderer { renderer ->
        FrameReader(renderer).use { reader ->
            val picture = reader.picture(frame(Glow(LIGHT, floatArrayOf(0.5f, 0.5f), 0.5f)), emptyList())
            // The farthest corner is 100 pixels away, so the light ends after 50.
            assertNear(200, picture.pixel(80, 60)[0])
            assertNear(125, picture.pixel(105, 60)[0])
            assertEquals(listOf(50, 50, 50), picture.pixel(135, 60))
            assertEquals(listOf(50, 50, 50), picture.pixel(0, 0))
        }
    }

    @Test
    fun withoutALightTheGroundIsPlain() = withRenderer { renderer ->
        FrameReader(renderer).use { reader ->
            val picture = reader.picture(frame(null), emptyList())
            assertTrue((0 until WIDTH * HEIGHT).all { picture.pixel(it % WIDTH, it / WIDTH) == listOf(50, 50, 50) })
        }
    }

    private fun assertNear(expected: Int, actual: Int) = assertTrue(abs(expected - actual) <= 3, "$actual is not near $expected")

    private fun frame(glow: Glow?): Frame = flatFrame().let {
        Frame(WIDTH, HEIGHT, it.camera, Background(GROUND, GROUND, glow))
    }

    private companion object {
        const val WIDTH = 160
        const val HEIGHT = 120
        val GROUND = floatArrayOf(50 / 255f, 50 / 255f, 50 / 255f, 1f)
        val LIGHT = floatArrayOf(200 / 255f, 200 / 255f, 200 / 255f, 1f)
    }
}
