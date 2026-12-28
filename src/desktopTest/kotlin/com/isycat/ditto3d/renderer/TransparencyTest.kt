package com.isycat.ditto3d.renderer

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class TransparencyTest {
    @Test
    fun layersLieInTheOrderOfTheirDepthHoweverTheyAreDrawn() = withReaders { renderer, reader ->
        val layers = COLOURS.indices.toList()
        layers.forEach { i -> square(z = i * 0.5f).data { renderer.setMesh(i + 1L, it) } }
        val wanted = layers.fold(BLACK) { behind, i -> mix(behind, reader.alone(renderer, i), HALF) }
        for (order in listOf(layers, layers.reversed(), layers.shuffled(Random(1)))) {
            layers.forEach { renderer.colour(it, alpha = 0x80) }
            assertNear(wanted, reader.picture(solidFrame, order.map { draw(it) }).pixel(32, 32), "drawn as $order")
        }
    }

    @Test
    fun theLayersOfOneMeshLieInOrderToo() = withReaders { renderer, reader ->
        val count = 4
        val pictures = listOf(0 until count, (0 until count).reversed()).map { order ->
            val mesh = TestMesh(4 * count, order.flatMap { layer -> listOf(0, 1, 2, 0, 2, 3).map { layer * 4 + it } }.toIntArray())
            for (layer in 0 until count) {
                val at = layer * mesh.vertices.size / count
                // Each layer has a quarter of the texture to itself.
                val square = square(z = layer * 0.5f)
                for (corner in 0 until 4) square.vertices[corner * VERTEX_INTS + 6] = ((layer + 0.5f) / count).toRawBits()
                square.vertices.copyInto(mesh.vertices, at)
            }
            IntArray(count) { COLOURS[it] or (0x80 shl 24) }.view { renderer.setTexture(1, count, 1, it, colour = true) }
            mesh.data { renderer.setMesh(1, it) }
            reader.picture(solidFrame, listOf(MeshDraw(1, listOf(Material(baseColour = 1)))))
        }
        assertEquals(0, pictures[0].differenceTo(pictures[1]))
        assertNotEquals(BLACK, pictures[0].pixel(32, 32))
    }

    @Test
    fun surfacesThatCrossSwapPlacesWhereTheyDo() = withReaders { renderer, reader ->
        for (i in 0..1) {
            val tilt = if (i == 0) 1f else -1f
            val mesh = square()
            for (corner in 0 until 4) {
                val x = Float.fromBits(mesh.vertices[corner * VERTEX_INTS])
                mesh.vertices[corner * VERTEX_INTS + 2] = (x * tilt).toRawBits()
            }
            mesh.data { renderer.setMesh(i + 1L, it) }
        }
        val alone = List(2) { reader.alone(renderer, it) }
        for (i in 0..1) renderer.colour(i, alpha = 0x80)
        val picture = reader.picture(solidFrame, listOf(draw(0), draw(1)))
        assertNear(mix(mix(BLACK, alone[0], HALF), alone[1], HALF), picture.pixel(8, 32), "left")
        assertNear(mix(mix(BLACK, alone[1], HALF), alone[0], HALF), picture.pixel(56, 32), "right")
    }

    @Test
    fun whatLiesBehindManyLayersStillShows() = withReaders { renderer, reader ->
        val count = 12
        for (i in 0 until count) square(z = i * 0.25f).data { renderer.setMesh(i + 1L, it) }
        val colour = reader.alone(renderer, 0)
        renderer.colour(0, alpha = 0x20)
        val draws = List(count) { MeshDraw(it + 1L, listOf(Material(baseColour = 1))) }
        val wanted = (0 until count).fold(BLACK) { behind, _ -> mix(behind, colour, 0x20 / 255.0) }
        assertNear(wanted, reader.picture(solidFrame, draws).pixel(32, 32), "all alike")
    }

    @Test
    fun opaqueSurfacesHideLayersBehindThemAndShowThroughThoseInFront() = withReaders { renderer, reader ->
        for (i in 0..2) square(z = i * 0.5f).data { renderer.setMesh(i + 1L, it) }
        val alone = List(3) { reader.alone(renderer, it) }
        renderer.colour(0, alpha = 0x80)
        renderer.colour(2, alpha = 0x80)
        val draws = listOf(draw(2), draw(0), draw(1))
        assertNear(mix(alone[1], alone[2], HALF), reader.picture(solidFrame, draws).pixel(32, 32), "opaque in the middle")
    }

    @Test
    fun aTextureWithBothHidesOnlyWhereItIsOpaque() = withReaders { renderer, reader ->
        square(z = 0f).data { renderer.setMesh(1, it) }
        square(z = 1f).data { renderer.setMesh(2, it) }
        val alone = List(2) { reader.alone(renderer, it) }
        val half = IntArray(64 * 64) { COLOURS[1] or (if (it % 64 < 32) 0xFF shl 24 else 0) }
        half.view { renderer.setTexture(2, 64, 64, it, colour = true) }
        val picture = reader.picture(solidFrame, listOf(draw(1), draw(0)))
        assertNear(alone[1], picture.pixel(12, 32), "opaque")
        assertNear(alone[0], picture.pixel(52, 32), "a hole")
    }

    @Test
    fun edgesBehindATransparentSurfaceStayHidden() = withReaders { renderer, reader ->
        square(z = 1f).data { renderer.setMesh(1, it) }
        renderer.colour(0, alpha = 0x80)
        fun line(z: Float) = Overlays(
            lines = OverlayVertices(floatArrayOf(-1f, 0f, z, 1f, 1f, 1f, 1f, 1f, 0f, z, 1f, 1f, 1f, 1f)),
        )
        val without = reader.picture(solidFrame, listOf(draw(0)))
        assertEquals(0, reader.picture(solidFrame, listOf(draw(0)), line(0f)).differenceTo(without))
        assertNotEquals(0, reader.picture(solidFrame, listOf(draw(0)), line(1.1f)).differenceTo(without))
    }

    @Test
    fun anUpdateThatMakesATextureTransparentIsSeen() = withReaders { renderer, reader ->
        square(z = 0f).data { renderer.setMesh(1, it) }
        square(z = 1f).data { renderer.setMesh(2, it) }
        val alone = List(2) { reader.alone(renderer, it) }
        val texels = IntArray(16 * 16) { COLOURS[1] or (0xFF shl 24) }
        texels.view { renderer.setTexture(2, 16, 16, it, colour = true) }
        assertNear(alone[1], reader.picture(solidFrame, listOf(draw(1), draw(0))).pixel(32, 32), "before")
        texels.fill(COLOURS[1] or (0x80 shl 24))
        texels.view { renderer.updateTexture(2, it, listOf(Area(0, 0, 16, 16))) }
        assertNear(mix(alone[0], alone[1], HALF), reader.picture(solidFrame, listOf(draw(1), draw(0))).pixel(32, 32), "after")
    }
}
