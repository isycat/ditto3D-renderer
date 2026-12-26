package com.isycat.ditto3d.renderer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class BackFaceTest {
    private val baseColourOnly = flatFrame(channel = Channel.BASE_COLOUR)
    private val red = listOf(255, 0, 0)
    private val blue = listOf(0, 0, 255)

    @Test
    fun aFaceSeenFromBehindIsLeftOutOnlyWhereItsMaterialSaysSo() = withScene { reader ->
        for (hides in listOf(false, true)) {
            val draws = listOf(MeshDraw(BODY, listOf(Material(baseColour = RED))), MeshDraw(SHELL, listOf(shell(hides))))
            assertEquals(if (hides) red else blue, reader.picture(baseColourOnly, draws).pixel(32, 32), "hides $hides")
        }
    }

    @Test
    fun aFaceSeenFromTheFrontStays() = withScene { reader ->
        val draws = listOf(MeshDraw(BODY, listOf(Material(baseColour = RED, hidesBacks = true))))
        assertEquals(red, reader.picture(baseColourOnly, draws).pixel(32, 32))
    }

    @Test
    fun hiddenBacksGiveNoGlowAndNoOutline() = withScene { reader ->
        val nothing = reader.picture(flatFrame(bloom = true), emptyList())
        for (selected in listOf(false, true)) {
            val glowing = Material(emission = BLUE)
            val shown = reader.picture(flatFrame(bloom = true), listOf(MeshDraw(SHELL, listOf(glowing), selected)))
            assertNotEquals(0, shown.differenceTo(nothing))
            val hidden = reader.picture(flatFrame(bloom = true), listOf(MeshDraw(SHELL, listOf(glowing.copy(hidesBacks = true)), selected)))
            assertEquals(0, hidden.differenceTo(nothing), "selected $selected")
        }
    }

    @Test
    fun xrayShowsThemAnyway() = withScene { reader ->
        val frame = flatFrame(shading = Shading.XRAY)
        val both = reader.picture(frame, listOf(MeshDraw(SHELL, listOf(shell(hides = false)))))
        assertEquals(0, both.differenceTo(reader.picture(frame, listOf(MeshDraw(SHELL, listOf(shell(hides = true)))))))
    }

    private fun shell(hides: Boolean) = Material(baseColour = BLUE, hidesBacks = hides)

    /** A square that faces the camera, and a smaller one before it that faces away. */
    private fun withScene(test: (FrameReader) -> Unit) = withRenderer { renderer ->
        intArrayOf(0xFFFF0000.toInt()).view { renderer.setTexture(RED, 1, 1, it, colour = false) }
        intArrayOf(0xFF0000FF.toInt()).view { renderer.setTexture(BLUE, 1, 1, it, colour = false) }
        square().data { renderer.setMesh(BODY, it) }
        val inside = TestMesh(4, intArrayOf(0, 2, 1, 0, 3, 2))
        square(size = 0.5f, z = 1f).vertices.copyInto(inside.vertices)
        inside.data { renderer.setMesh(SHELL, it) }
        FrameReader(renderer).use(test)
    }

    private companion object {
        const val BODY = 1L
        const val SHELL = 2L
        const val RED = 1L
        const val BLUE = 2L
    }
}
