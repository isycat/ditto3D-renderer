package com.isycat.ditto3d.renderer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Closed surfaces, which have edges and corners between their layers. */
class TransparentShapesTest {
    /** A surface found twice or missed at a pixel would show as a speckle, most of all at the steep rim. */
    @Test
    fun bothSidesOfABallShowOnceAtEveryPixel() = withReaders { renderer, reader ->
        ball().data { renderer.setMesh(1, it) }
        // All its normals are alike, so it has one colour.
        val colour = reader.alone(renderer, 0)
        val wanted = mix(mix(BLACK, colour, HALF), colour, HALF)
        renderer.colour(0, alpha = 0x80)
        for (size in listOf(64, 301)) {
            val picture = reader.picture(flatFrame(size, size, Shading.SOLID), listOf(draw(0)))
            for (y in 0 until size) {
                for (x in 0 until size) {
                    val fromCentre = hypot(x + 0.5 - size / 2.0, y + 0.5 - size / 2.0) / (size / 2.0)
                    if (fromCentre < RADIUS * cos(PI / CORNERS) - 2.0 / size) assertNear(wanted, picture.pixel(x, y), "$x, $y of $size")
                }
            }
        }
    }

    /** Seen at an angle and from nearby, a ring has none, two or four layers, and never an odd number. */
    @Test
    fun everyLayerOfARingShowsOnceInPerspective() {
        var layers = IntArray(0)
        withReaders { renderer, reader ->
            ring().data { renderer.setMesh(1, it) }
            val colour = reader.alone(renderer, 0, square())
            ring().data { renderer.setMesh(1, it) }
            renderer.colour(0, alpha = 0x80)
            val shades = (1..4).runningFold(BLACK) { behind, _ -> mix(behind, colour, HALF) }
            val size = 256
            val picture = reader.picture(perspective(size), listOf(draw(0)))
            fun near(x: Int, y: Int) = (0..4).filter { n -> (0..2).all { abs(shades[n][it] - picture.pixel(x, y)[it]) <= 3 } }
            if (layers.isEmpty()) {
                layers = IntArray(size * size) { near(it % size, it / size).singleOrNull() ?: -1 }
                assertEquals(setOf(0, 2, 4), layers.toSet())
            } else {
                // With more samples a pixel at an edge has a colour between two others. The tip of a triangle can lie between
                // the pixels' centres, where one sample does not see it.
                val inside = (1 until size - 1).flatMap { y -> (1 until size - 1).map { x -> y to x } }
                val wrong = inside.filter { (y, x) ->
                    val around = (-1..1).flatMap { dy -> (-1..1).map { dx -> layers[(y + dy) * size + x + dx] } }.toSet()
                    around.size == 1 && around != near(x, y).toSet()
                }
                assertTrue(wrong.size <= 2, "wrong at $wrong")
            }
        }
    }

    @Test
    fun anUnusedTransparentTexelChangesNothing() = withReaders { renderer, reader ->
        ball().data { renderer.setMesh(1, it) }
        val texels = IntArray(64 * 64) { COLOURS[0] or (0xFF shl 24) }
        val pictures = listOf(0xFF, 0).map { alpha ->
            // The ball's texture coordinates are all in the middle.
            texels[0] = COLOURS[0] or (alpha shl 24)
            texels.view { renderer.setTexture(1, 64, 64, it, colour = true) }
            reader.picture(solidFrame, listOf(draw(0)))
        }
        assertTrue(pictures[0].differenceTo(pictures[1]) <= 1)
    }

    /** A camera that looks along -Z from 2.2 away, with its near plane at 0.01 and the far one at 100. */
    private fun perspective(size: Int): Frame {
        val flat = flatFrame(size, size, Shading.SOLID)
        val (near, far, away) = listOf(0.01f, 100f, 2.2f)
        val a = -(far + near) / (far - near)
        val b = -2 * far * near / (far - near)
        val camera = Camera(
            floatArrayOf(1.4f, 0f, 0f, 0f, 0f, 1.4f, 0f, 0f, 0f, 0f, a, -1f, 0f, 0f, b - a * away, away),
            position = floatArrayOf(0f, 0f, away),
            viewDirection = floatArrayOf(0f, 0f, 1f),
            right = floatArrayOf(1f, 0f, 0f),
            up = floatArrayOf(0f, 1f, 0f),
            distance = away,
            orthographic = true,
        )
        return Frame(size, size, camera, flat.background, shading = Shading.SOLID)
    }

    private fun ring(): TestMesh = tube { along, across ->
        val from = 0.7 + 0.25 * cos(across)
        val (x, y, z) = listOf(from * cos(along), 0.25 * sin(across), from * sin(along))
        // Tilted, so that one side of it is seen through the other.
        listOf(x, y * cos(TILT) - z * sin(TILT), y * sin(TILT) + z * cos(TILT))
    }

    private fun ball(): TestMesh = tube { around, twiceDown ->
        val down = twiceDown / 2
        listOf(sin(down) * cos(around), cos(down), sin(down) * sin(around)).map { it * RADIUS }
    }

    /** A closed surface from two angles, each once around. */
    private fun tube(place: (Double, Double) -> List<Double>): TestMesh {
        val row = CORNERS + 1
        val indices = (0 until RINGS * CORNERS).flatMap { i ->
            val a = i / CORNERS * row + i % CORNERS
            listOf(a, a + 1, a + row + 1, a, a + row + 1, a + row)
        }
        return TestMesh((RINGS + 1) * row, indices.toIntArray()).also { mesh ->
            for (i in 0 until mesh.vertexCount) {
                val (x, y, z) = place(2 * PI * (i % row) / CORNERS, 2 * PI * (i / row) / RINGS).map { it.toFloat() }
                mesh.set(i, x, y, z, 0.5f, 0.5f)
            }
        }
    }

    private companion object {
        const val RADIUS = 0.8
        const val TILT = 0.35
        const val RINGS = 40
        const val CORNERS = 80
    }
}
