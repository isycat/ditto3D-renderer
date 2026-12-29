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

    @Test
    fun theAlphaOfTheColoursIsHowStrongTheLinesAre() = withRenderer { renderer ->
        FrameReader(renderer).use { reader ->
            val look = Grid(1f, 1e6f, ONE, floatArrayOf(0f, 0f), RED.withAlpha(0.2f), GREEN.withAlpha(0.5f), BLUE)
            // A pixel's middle is half a pixel from a line's, so it gets 0.63 of a strong line, 0.57 of a thin one and 0.68 of an axis.
            val picture = reader.picture(fromAbove(look, reach = 8f), emptyList())
            fun red(x: Float) = (-2..2).maxOf { picture.pixel(((x / 8f + 1) * SIZE / 2).toInt() + it, SIZE / 2 + 80)[0] }
            assertEquals(0.63 * 0.2 * 255, red(5f).toDouble(), 2.0, "every fifth line")
            assertEquals(0.57 * 0.12 * 255, red(2f).toDouble(), 2.0, "the lines between")
            assertEquals(0.68 * 0.5 * 255, picture.axisX(2.5f, 8f).toDouble(), 2.0, "an axis")
        }
    }

    @Test
    fun aGridWithoutOpacityLeavesTheLightAlone() = withRenderer { renderer ->
        FrameReader(renderer).use { reader ->
            val none = Grid(1f, 40f, ONE, floatArrayOf(0f, 0f), RED.withAlpha(0f), GREEN, BLUE)
            val without = reader.picture(fromAbove(null, light = LIGHT), emptyList())
            assertEquals(0, reader.picture(fromAbove(none, light = LIGHT), emptyList()).differenceTo(without))
        }
    }

    @Test
    fun theLightBehindTheGridFadesAwayWhereTheGridShows() = withRenderer { renderer ->
        FrameReader(renderer).use { reader ->
            // Lines this far apart leave the ground between them bare. The grid is whole up to 14 from its middle.
            val grid = spots(1f, 24f, 0f, 28f, step = 1000f)
            val lit = reader.picture(fromAbove(null, light = LIGHT), emptyList())
            val picture = reader.picture(fromAbove(grid, light = LIGHT), emptyList())
            fun Picture.at(x: Float) = pixel(((x / REACH + 1) * SIZE / 2).toInt(), SIZE / 2 + 4)[1]
            assertTrue(lit.at(24f) > 100)
            assertEquals(0, picture.at(24f), "the grid is whole here")
            assertTrue(picture.at(44f) in 1 until lit.at(44f), "the grid fades here")
            assertEquals(lit.at(-8f), picture.at(-8f), "there is no grid here")
        }
    }

    private fun FloatArray.withAlpha(alpha: Float) = floatArrayOf(this[0], this[1], this[2], alpha)

    private fun spots(fadeRadius: Float, vararg circles: Float, step: Float = 1f) =
        Grid(step, fadeRadius, ONE, floatArrayOf(0f, 0f), RED, GREEN, BLUE, GridSpots(circles))

    /** Looks down at the ground up to [reach] from the origin, with X to the right. */
    private fun fromAbove(grid: Grid?, reach: Float = REACH, light: Glow? = null) = Frame(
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
        Background(floatArrayOf(0f, 0f, 0f, 1f), floatArrayOf(0f, 0f, 0f, 1f), light),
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
        val LIGHT = Glow(floatArrayOf(1f, 1f, 1f, 1f), floatArrayOf(0.5f, 0.5f), 1.5f)
        val ONE = floatArrayOf(1f, 1f)
        val RED = floatArrayOf(1f, 0f, 0f, 1f)
        val GREEN = floatArrayOf(0f, 1f, 0f, 1f)
        val BLUE = floatArrayOf(0f, 0f, 1f, 1f)
    }
}
