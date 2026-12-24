package com.isycat.ditto3d.renderer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RendererTest {
    private val baseColourOnly = flatFrame(channel = Channel.BASE_COLOUR)

    @Test
    fun aTextureIsDrawnUprightInItsOwnColours() = withRenderer { renderer ->
        val pixels = IntArray(64 * 64) { if (it / 64 < 32) 0xFFC86432.toInt() else 0xFF0A141E.toInt() }
        pixels.view { renderer.setTexture(1, 64, 64, it, colour = false) }
        square().data { renderer.setMesh(1, it) }
        FrameReader(renderer).use { reader ->
            val picture = reader.picture(baseColourOnly, listOf(MeshDraw(1, listOf(Material(baseColour = 1)))))
            assertEquals(listOf(200, 100, 50), picture.pixel(32, 8))
            assertEquals(listOf(10, 20, 30), picture.pixel(32, 56))
        }
    }

    @Test
    fun everyRunIsDrawnWithItsOwnMaterial() = withRenderer { renderer ->
        intArrayOf(0xFFFF0000.toInt()).view { renderer.setTexture(1, 1, 1, it, colour = false) }
        intArrayOf(0xFF0000FF.toInt()).view { renderer.setTexture(2, 1, 1, it, colour = false) }
        square().data(listOf(MaterialRun(0, 0, 3), MaterialRun(1, 3, 3))) { renderer.setMesh(1, it) }
        FrameReader(renderer).use { reader ->
            val picture = reader.picture(baseColourOnly, listOf(MeshDraw(1, listOf(Material(baseColour = 1), Material(baseColour = 2)))))
            assertEquals(listOf(255, 0, 0), picture.pixel(60, 40))
            assertEquals(listOf(0, 0, 255), picture.pixel(4, 24))
        }
    }

    @Test
    fun smallerLevelsHoldTheMeanOfPlainNumbersAndTheMeanLightOfColours() = withRenderer { renderer ->
        val checks = IntArray(256 * 256) { if ((it / 256 + it) % 2 == 0) -1 else 0xFF000000.toInt() }
        square(size = 0.25f).data { renderer.setMesh(1, it) }
        FrameReader(renderer).use { reader ->
            fun centre(colour: Boolean): Int {
                checks.view { renderer.setTexture(1, 256, 256, it, colour) }
                return reader.picture(baseColourOnly, listOf(MeshDraw(1, listOf(Material(baseColour = 1))))).pixel(32, 32)[0]
            }
            assertTrue(centre(colour = false) in 126..130)
            assertTrue(centre(colour = true) in 186..190)
        }
    }

    @Test
    fun anUpdatedAreaLooksLikeAWholeUpload() = withRenderer { renderer ->
        val size = 200
        val pixels = IntArray(size * size) { 0xFF000000.toInt() or (it * 40_503 and 0xFFFFFF) }
        pixels.view { renderer.setTexture(1, size, size, it, colour = true) }
        val areas = listOf(Area(3, 5, 41, 77), Area(150, 0, 50, 9), Area(199, 199, 1, 1))
        for (area in areas) {
            for (y in area.y until area.bottom) for (x in area.x until area.right) pixels[y * size + x] = 0xFF20C0F0.toInt()
        }
        pixels.view { renderer.updateTexture(1, it, areas) }
        pixels.view { renderer.setTexture(2, size, size, it, colour = true) }
        FrameReader(renderer).use { reader ->
            for (meshSize in listOf(1f, 0.4f, 0.1f)) {
                square(meshSize).data { renderer.setMesh(1, it) }
                val updated = reader.picture(baseColourOnly, listOf(MeshDraw(1, listOf(Material(baseColour = 1)))))
                val whole = reader.picture(baseColourOnly, listOf(MeshDraw(1, listOf(Material(baseColour = 2)))))
                assertEquals(0, updated.differenceTo(whole), "at size $meshSize")
            }
        }
    }

    @Test
    fun aChangedMeshSendsOnlyTheChangeAndLooksLikeAWholeUpload() = withRenderer { renderer ->
        val mesh = disc(corners = 2000, radius = 0.6f)
        mesh.data { renderer.setMesh(1, it) }
        for (i in 101..200) mesh.set(i, 0f, 0.9f, 0f)
        val before = renderer.sentMeshBytes
        mesh.data { renderer.updateMesh(1, it, MeshChange(vertices = listOf(101..200))) }
        assertEquals(100L * MeshData.VERTEX_BYTES, renderer.sentMeshBytes - before)
        mesh.data { renderer.setMesh(2, it) }
        FrameReader(renderer).use { reader ->
            val changed = reader.picture(flatFrame(), listOf(MeshDraw(1)))
            assertEquals(0, changed.differenceTo(reader.picture(flatFrame(), listOf(MeshDraw(2)))))
            assertNotEquals(0.0, changed.mean(channel = 0))
        }
    }

    @Test
    fun replacedVerticesLookLikeAWholeUpload() = withRenderer { renderer ->
        val mesh = disc(corners = 200, radius = 0.6f)
        mesh.data { renderer.setMesh(1, it) }
        for (i in 11..20) mesh.set(i, 0f, 0.9f, 0f)
        val part = mesh.vertices.copyOfRange(11 * 12, 21 * 12)
        part.view { renderer.replaceVertices(1, 11, it) }
        mesh.data { renderer.setMesh(2, it) }
        FrameReader(renderer).use { reader ->
            assertEquals(0, reader.picture(flatFrame(), listOf(MeshDraw(1))).differenceTo(reader.picture(flatFrame(), listOf(MeshDraw(2)))))
        }
    }

    @Test
    fun aTextureOfTheOtherByteOrderLooksTheSame() = withRenderer { renderer ->
        square(size = 0.5f).data { renderer.setMesh(1, it) }
        intArrayOf(0xFF2060E0.toInt()).view { renderer.setTexture(1, 1, 1, it, colour = true) }
        intArrayOf(0xFFE06020.toInt()).view { renderer.setTexture(2, 1, 1, it, colour = true, PixelOrder.RGBA) }
        FrameReader(renderer).use { reader ->
            val (bgra, rgba) = listOf(1L, 2L).map { reader.picture(baseColourOnly, listOf(MeshDraw(1, listOf(Material(baseColour = it))))) }
            assertEquals(0, bgra.differenceTo(rgba))
        }
    }

    @Test
    fun aMeshThatOutgrowsItsBuffersIsSentWhole() = withRenderer { renderer ->
        disc(corners = 8, radius = 0.5f).data { renderer.setMesh(1, it) }
        disc(corners = 5000, radius = 0.9f).data {
            renderer.updateMesh(1, it, MeshChange(vertices = listOf(0..1)))
            renderer.setMesh(2, it)
        }
        FrameReader(renderer).use { reader ->
            assertEquals(0, reader.picture(flatFrame(), listOf(MeshDraw(1))).differenceTo(reader.picture(flatFrame(), listOf(MeshDraw(2)))))
        }
    }

    @Test
    fun theOutlineMaskIsKeptWhileNothingInItChanges() = withRenderer { renderer ->
        val mesh = square(size = 0.5f)
        mesh.data { renderer.setMesh(1, it) }
        val draws = listOf(MeshDraw(1, selected = true))
        FrameReader(renderer).use { reader ->
            val first = reader.picture(flatFrame(), draws)
            assertEquals(0, first.differenceTo(reader.picture(flatFrame(), draws)))
            assertEquals(1, renderer.outlineMasksDrawn)
            reader.picture(flatFrame(scale = 0.8f), draws)
            assertEquals(2, renderer.outlineMasksDrawn)
            mesh.vertices.view { renderer.updateVertices(1, it, listOf(0..3)) }
            reader.picture(flatFrame(scale = 0.8f), draws)
            assertEquals(3, renderer.outlineMasksDrawn)
            assertNotEquals(0, first.differenceTo(reader.picture(flatFrame(), listOf(MeshDraw(1)))))
        }
    }

    @Test
    fun everyKindOfOverlayAndEffectIsAccepted() = withRenderer { renderer ->
        intArrayOf(-1).view { renderer.setTexture(1, 1, 1, it, colour = true) }
        square(size = 0.5f).data { renderer.setMesh(1, it) }
        val white = floatArrayOf(1f, 1f, 1f, 1f)
        fun line(x: Float, y: Float) = floatArrayOf(x, y, 0.5f) + white
        fun point(x: Float, y: Float) = floatArrayOf(-0.8f, -0.8f, 0.5f, x, y) + white + 9f
        fun plane(x: Float, y: Float) = floatArrayOf(x, y, 0.5f, 0f, 0f, 1f, x, y) + white
        val corners = listOf(-1f to 0.7f, 1f to 0.7f, 0f to 1f)
        val dot = listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to -1f, 1f to 1f, -1f to 1f)
        val overlays = Overlays(
            triangles = OverlayVertices(corners.map { (x, y) -> line(x, y) }.reduce(FloatArray::plus)),
            planes = OverlayVertices(corners.map { (x, y) -> plane(x, y) }.reduce(FloatArray::plus)),
            lines = OverlayVertices(line(-1f, -0.9f) + line(1f, -0.9f), version = 1),
            points = OverlayVertices(dot.map { (x, y) -> point(x, y) }.reduce(FloatArray::plus)),
            topLines = OverlayVertices(line(-1f, 0f) + line(1f, 0f)),
            topPoints = OverlayVertices(dot.map { (x, y) -> point(x, y) }.reduce(FloatArray::plus)),
        )
        val colour = floatArrayOf(0.5f, 0.5f, 0.5f, 1f)
        val grid = Grid(1f, 10f, floatArrayOf(10f, 10f), floatArrayOf(0f, 0f), colour, colour, colour)
        val draws = listOf(MeshDraw(1, listOf(Material(emission = 1)), selected = true))
        FrameReader(renderer).use { reader ->
            for (shading in Shading.entries) {
                val frame = flatFrame(shading = shading, grid = grid, bloom = true)
                val picture = reader.picture(frame, draws, overlays)
                assertEquals(listOf(255, 255, 255), picture.pixel(6, 57), "the point, with $shading")
            }
            val plain = reader.picture(flatFrame(), draws).pixel(12, 32)
            val glowing = reader.picture(flatFrame(bloom = true), draws).pixel(12, 32)
            assertTrue(glowing[0] > plain[0], "$glowing is brighter than $plain beside a glowing mesh")
        }
    }
}
