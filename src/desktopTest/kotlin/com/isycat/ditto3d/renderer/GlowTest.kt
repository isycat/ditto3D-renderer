package com.isycat.ditto3d.renderer

import kotlin.test.Test
import kotlin.test.assertTrue

class GlowTest {
    @Test
    fun aDisplacedSurfaceGlowsWhereItIsDrawn() = withRenderer { renderer ->
        intArrayOf(-1).view { renderer.setTexture(1, 1, 1, it, colour = false) }
        square(size = 0.25f).data { renderer.setMesh(1, it) }
        square(size = 0.25f, z = 0.5f).data { renderer.setMesh(2, it) }
        val material = listOf(Material(emission = 1, surface = 1))
        FrameReader(renderer).use { reader ->
            val moved = reader.picture(flatFrame(bloom = true, slant = 1f, displacement = 0.5f), listOf(MeshDraw(1, material)))
            val there = reader.picture(flatFrame(bloom = true, slant = 1f), listOf(MeshDraw(2, material)))
            assertTrue(there.pixel(37, 32)[0] > 0, "a glow beside the surface")
            assertTrue(moved.differenceTo(there) <= 2, "differs by ${moved.differenceTo(there)}")
        }
    }
}
