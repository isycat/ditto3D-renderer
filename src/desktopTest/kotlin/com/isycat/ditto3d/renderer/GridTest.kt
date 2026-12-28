package com.isycat.ditto3d.renderer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GridTest {
    @Test
    fun withoutSpotsTheGridFadesWithTheSquareOfTheDistance() = withRenderer { renderer ->
        FrameReader(renderer).use { reader ->
            val picture = reader.picture(fromAbove(Grid(1f, 40f, ONE, floatArrayOf(0f, 0f), RED, GREEN, BLUE)), emptyList())
            val near = picture.axisX(2.5f)
            assertEquals(0.75 * near, picture.axisX(20.5f).toDouble(), 4.0)
            assertEquals(0, picture.axisX(42.5f))
        }
    }

    @Test
    fun withSpotsTheGridShowsOnlyThereAndIsWholeInTheirInnerHalf() = withRenderer { renderer ->
        FrameReader(renderer).use { reader ->
            val picture = reader.picture(fromAbove(spots(1f, 20f, 0f, 16f)), emptyList())
            assertEquals(picture.axisX(20.5f), picture.axisX(27.5f))
            assertTrue(picture.axisX(32.5f) in 1 until picture.axisX(27.5f))
            assertEquals(0, picture.axisX(37.5f))
            assertEquals(0, picture.axisX(2.5f))
        }
    }

    @Test
    fun aSpotKeepsItsSizeOnTheGroundHoweverFarTheCameraIs() = withRenderer { renderer ->
        FrameReader(renderer).use { reader ->
            for ((step, reach) in listOf(0.5f to 12f, 1f to 48f, 10f to 96f)) {
                val picture = reader.picture(fromAbove(spots(step * 40, 0f, 0f, 9f, step = step), reach), emptyList())
                assertEquals(picture.axisX(0.75f, reach), picture.axisX(4.25f, reach), "whole within half, seen $reach far")
                assertTrue(picture.axisX(7.25f, reach) in 1 until picture.axisX(4.25f, reach), "fading, seen $reach far")
                assertEquals(0, picture.axisX(9.5f, reach), "nothing outside, seen $reach far")
            }
        }
    }

    @Test
    fun theSpotsAreKeptWhileOnlyTheCameraMoves() = withRenderer { renderer ->
        FrameReader(renderer).use { reader ->
            for (i in 1..5) reader.picture(fromAbove(spots(i.toFloat(), 0f, 0f, 9f), reach = 40f + i), emptyList())
            assertEquals(1, renderer.gridSpotUpdates)
            reader.picture(fromAbove(spots(1f, 1f, 0f, 9f)), emptyList())
            assertEquals(2, renderer.gridSpotUpdates)
        }
    }

    private fun spots(fadeRadius: Float, vararg circles: Float, step: Float = 1f) =
        Grid(step, fadeRadius, ONE, floatArrayOf(0f, 0f), RED, GREEN, BLUE, GridSpots(circles))

    /** Looks down at the ground up to [reach] from the origin, with X to the right. */
    private fun fromAbove(grid: Grid, reach: Float = REACH) = Frame(
        SIZE,
        SIZE,
        Camera(
            viewProjection = floatArrayOf(1 / reach, 0f, 0f, 0f, 0f, 0f, -0.01f, 0f, 0f, -1 / reach, 0f, 0f, 0f, 0f, 0f, 1f),
            position = floatArrayOf(0f, 50f, 0f),
            viewDirection = floatArrayOf(0f, 1f, 0f),
            right = floatArrayOf(1f, 0f, 0f),
            up = floatArrayOf(0f, 0f, -1f),
            distance = reach,
            orthographic = true,
        ),
        Background(floatArrayOf(0f, 0f, 0f, 1f), floatArrayOf(0f, 0f, 0f, 1f)),
        grid,
    )

    /** How green the X axis is at [x]. */
    private fun Picture.axisX(x: Float, reach: Float = REACH): Int {
        val column = ((x / reach + 1) * SIZE / 2).toInt()
        return (SIZE / 2 - 1..SIZE / 2).maxOf { pixel(column, it)[1] }
    }

    private companion object {
        const val SIZE = 512
        const val REACH = 48f
        val ONE = floatArrayOf(1f, 1f)
        val RED = floatArrayOf(1f, 0f, 0f, 1f)
        val GREEN = floatArrayOf(0f, 1f, 0f, 1f)
        val BLUE = floatArrayOf(0f, 0f, 1f, 1f)
    }
}
