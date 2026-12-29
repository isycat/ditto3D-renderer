package com.isycat.ditto3d.renderer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CloseTest {
    private val materials = listOf(Material(baseColour = 1, emission = 1))
    private val draws = listOf(MeshDraw(1, materials, selected = true))
    private val transparentDraws = listOf(MeshDraw(1, materials, opacity = 0.5f))

    /** [withRenderer] closes each of them a second time. */
    @Test
    fun aClosedRendererKeepsNothing() = withRenderer { renderer ->
        HeldObjects(renderer).use { held ->
            drawEverything(renderer)
            assertTrue(held.count() > 50, "a renderer in use holds ${held.count()} objects")
            renderer.close()
            assertEquals(0, held.count())
        }
    }

    @Test
    fun aRendererThatLostItsDeviceKeepsNothingEither() {
        val renderer = Renderer.open {} ?: return println("Skipped: there is no Vulkan or Metal here")
        HeldObjects(renderer).use { held ->
            drawEverything(renderer)
            renderer.loseDevice()
            renderer.close()
            renderer.close()
            assertEquals(0, held.count())
        }
    }

    @Test
    fun othersDrawOnWhenOneIsClosed() = withRenderer { staying ->
        square(size = 0.5f).data { staying.setMesh(1, it) }
        FrameReader(staying).use { reader ->
            val before = reader.picture(flatFrame(), listOf(MeshDraw(1)))
            repeat(2) {
                withRenderer { other ->
                    drawEverything(other)
                    // A frame of the one that stays is under way as the other closes.
                    Picture(64, 64).target { target -> reader.renderPipelined(flatFrame(), listOf(MeshDraw(1)), Overlays(), target) }
                }
                assertEquals(0, reader.picture(flatFrame(), listOf(MeshDraw(1))).differenceTo(before))
            }
        }
    }

    /** An app that closes them in the wrong order must not crash. */
    @Test
    fun aReaderCanBeClosedAfterItsRenderer() = withRenderer { renderer ->
        val reader = FrameReader(renderer)
        Picture(64, 64).target { reader.renderPipelined(flatFrame(), emptyList(), Overlays(), it) }
        renderer.close()
        reader.close()
    }

    @Test
    fun openingAndClosingAgainAndAgainTakesNoMoreMemory() {
        repeat(WARM_UPS) { withRenderer(test = ::drawEverything) }
        val before = processUse() ?: return println("Skipped: this system does not say what the program uses")
        repeat(ROUNDS) { withRenderer(test = ::drawEverything) }
        val after = checkNotNull(processUse())
        println("Before $ROUNDS renderers: $before, and after: $after")
        assertTrue(after.threads <= before.threads, "$before became $after")
        assertTrue(after.memory - before.memory < ROUNDS * FAR_LESS_THAN_A_RENDERER, "$before became $after")
    }

    /** Uses every kind of pass, target and pipeline. */
    private fun drawEverything(renderer: Renderer) {
        val pixels = IntArray(SIZE * SIZE) { 0xFFC86432.toInt() }
        pixels.view { renderer.setTexture(1, SIZE, SIZE, it, colour = true) }
        square(size = 0.5f).data { renderer.setMesh(1, it) }
        FrameReader(renderer).use { reader ->
            reader.picture(flatFrame(SIZE, SIZE, bloom = true), draws)
            reader.picture(flatFrame(SIZE, SIZE, bloom = true), transparentDraws)
        }
    }

    private companion object {
        const val WARM_UPS = 3
        const val ROUNDS = 10
        const val SIZE = 512

        /** In bytes. A renderer here takes about 100 MB, and memory that is free again does not all go back to the system. */
        const val FAR_LESS_THAN_A_RENDERER = 20_000_000L
    }
}

/** What WebGPU holds for a renderer. It can be asked after the renderer was closed too, until this is closed. */
internal expect class HeldObjects(renderer: Renderer) : AutoCloseable {
    fun count(): Long

    override fun close()
}

/** Has the renderer's device go away, as after a driver's restart. */
internal expect fun Renderer.loseDevice()

/** What the program uses of the system, or null where that is not known. */
internal expect fun processUse(): ProcessUse?

internal data class ProcessUse(val memory: Long, val threads: Int) {
    companion object {
        /** From the text of Linux's `/proc/self/status`. */
        fun of(status: String): ProcessUse {
            fun number(name: String) = status.lineSequence().first { it.startsWith("$name:") }.filter(Char::isDigit).toLong()
            return ProcessUse(memory = number("VmRSS") * 1024, threads = number("Threads").toInt())
        }
    }
}
