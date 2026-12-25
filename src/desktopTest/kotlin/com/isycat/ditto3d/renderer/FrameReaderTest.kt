package com.isycat.ditto3d.renderer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

class FrameReaderTest {
    private val draws = listOf(MeshDraw(1))

    @Test
    fun aPipelinedFrameArrivesWithALaterCall() = withSquare { reader ->
        val expected = reader.picture(flatFrame(), draws)
        val picture = Picture(64, 64)
        picture.target { target ->
            reader.renderPipelined(flatFrame(), draws, Overlays(), target)
            assertTrue(reader.flush(target))
            assertFalse(reader.flush(target), "nothing is left")
        }
        assertEquals(0, picture.differenceTo(expected))
    }

    @Test
    fun aReadyFrameCanBeTakenWithoutDrawing() = withSquare { reader ->
        val picture = Picture(64, 64)
        picture.target { target ->
            assertFalse(reader.takeReady(target))
            assertEquals(Duration.ZERO, reader.copyTime, "nothing was copied yet")
            reader.renderPipelined(flatFrame(), draws, Overlays(), target)
            val start = TimeSource.Monotonic.markNow()
            while (!reader.takeReady(target)) check(start.elapsedNow() < 30.seconds) { "The frame never came" }
            assertTrue(reader.copyTime > Duration.ZERO)
            assertFalse(reader.takeReady(target))
        }
        assertEquals(0, picture.differenceTo(reader.picture(flatFrame(), draws)))
    }

    @Test
    fun aSteadyStreamOfFramesDeliversTheNewestAndSurvivesAChangeOfSize() = withSquare { reader ->
        for (size in listOf(64, 50, 200)) {
            val picture = Picture(size, size)
            picture.target { target ->
                repeat(6) { reader.renderPipelined(flatFrame(size, size, scale = 1f - it * 0.1f), draws, Overlays(), target) }
                assertTrue(reader.flush(target))
            }
            assertEquals(0, picture.differenceTo(reader.picture(flatFrame(size, size, scale = 0.5f), draws)))
        }
    }

    private fun withSquare(test: (FrameReader) -> Unit) = withRenderer { renderer ->
        square(size = 0.5f).data { renderer.setMesh(1, it) }
        FrameReader(renderer).use(test)
    }
}
