package com.isycat.ditto3d.renderer

import kotlin.test.Test
import kotlin.test.assertEquals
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

    @Test
    fun theAlphaOfAnEmissionTellsHowBrightItIs() = withRenderer { renderer ->
        intArrayOf(DIM_RED).view { renderer.setTexture(1, 1, 1, it, colour = false) }
        intArrayOf(DIM_RED and 0xFFFFFF).view { renderer.setTexture(2, 1, 1, it, colour = false) }
        square().data { renderer.setMesh(1, it) }
        FrameReader(renderer).use { reader ->
            fun red(texture: Long, strength: Boolean): Int {
                val material = Material(emission = texture, emissionStrength = strength)
                return reader.picture(flatFrame(), listOf(MeshDraw(1, listOf(material)))).pixel(32, 32)[0]
            }
            val plain = red(1, strength = false)
            assertEquals(plain, red(1, strength = true))
            assertEquals(plain, red(2, strength = false))
            assertTrue(red(2, strength = true) > plain + 50, "brighter than $plain: ${red(2, strength = true)}")
        }
    }

    /** The glow is drawn smaller than the picture. A line that is thinner than one of its texels must not leave dark spots. */
    @Test
    fun theGlowLiesAllAlongAThinLine() = withRenderer { renderer ->
        intArrayOf(-1).view { renderer.setTexture(1, 1, 1, it, colour = false) }
        val line = square(size = 0.8f).apply {
            // Two pixels wide, in the middle of a texel of the glow.
            set(0, 0.035f, -0.8f, 0f)
            set(1, 0.085f, -0.8f, 0f)
            set(2, 0.085f, 0.8f, 0f)
            set(3, 0.035f, 0.8f, 0f)
        }
        line.data { renderer.setMesh(1, it) }
        FrameReader(renderer).use { reader ->
            val picture = reader.picture(flatFrame(bloom = true), listOf(MeshDraw(1, listOf(Material(emission = 1)))))
            for (x in listOf(32, 35)) assertTrue(picture.pixel(x, 32)[0] > 8, "no glow at $x: ${picture.pixel(x, 32)[0]}")
        }
    }

    @Test
    fun aGlowingLineLeavesADarkSurfaceBesideItDark() = withRenderer { renderer ->
        intArrayOf(-1).view { renderer.setTexture(1, 1, 1, it, colour = false) }
        intArrayOf(DARK_BARK).view { renderer.setTexture(2, 1, 1, it, colour = true) }
        square().data { renderer.setMesh(1, it) }
        val line = square(size = 0.8f, z = 0.5f).apply {
            set(0, 0f, -0.8f, 0.5f)
            set(1, 0.1f, -0.8f, 0.5f)
            set(2, 0.1f, 0.8f, 0.5f)
            set(3, 0f, 0.8f, 0.5f)
        }
        line.data { renderer.setMesh(2, it) }
        FrameReader(renderer).use { reader ->
            val draws = listOf(MeshDraw(1, listOf(Material(baseColour = 2))), MeshDraw(2, listOf(Material(emission = 1))))
            val (plain, glowing) = listOf(false, true).map { reader.picture(flatFrame(bloom = it), draws).pixel(42, 32)[0] }
            assertTrue(glowing in plain + 1..plain + 24, "$plain without glow, $glowing with it")
        }
    }

    @Test
    fun darkColoursStayAsTheyWerePainted() = withRenderer { renderer ->
        intArrayOf(DARK_BARK).view { renderer.setTexture(1, 1, 1, it, colour = true) }
        intArrayOf(ROUGH).view { renderer.setTexture(2, 1, 1, it, colour = false) }
        square().data { renderer.setMesh(1, it) }
        FrameReader(renderer).use { reader ->
            for (shading in listOf(Shading.STUDIO, Shading.SOLID, Shading.CLAY, Shading.MATCAP)) {
                val shown = reader.picture(flatFrame(shading = shading), listOf(MeshDraw(1, listOf(Material(baseColour = 1, surface = 2)))))
                val (red, green, blue) = shown.pixel(32, 32)
                assertTrue(red in 17..30 && green in 14..28 && blue in 11..26 && red > blue, "$shading shows ${shown.pixel(32, 32)}")
            }
        }
    }

    private companion object {
        /** Red 24, green 21 and blue 18. */
        const val DARK_BARK = 0xFF181512.toInt()
        const val ROUGH = 0x80FFE600.toInt()
        const val DIM_RED = 0xFF400000.toInt()
    }
}
