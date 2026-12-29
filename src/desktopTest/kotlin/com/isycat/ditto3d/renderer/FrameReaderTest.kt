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

    /** Every picture must be the frame that [FrameReader.delivered] names, also when the reader had to wait for the GPU. */
    @Test
    fun itSaysWhichFrameWasDelivered() = withSquare { reader ->
        fun frame(number: Long) = flatFrame(scale = 1f - number * 0.02f)
        val expected = HashMap<Long, Picture>()
        val pictures = ArrayList<Pair<Long, Picture>>()
        fun note(deliver: (PixelTarget) -> Boolean) {
            val picture = Picture(64, 64)
            picture.target { if (deliver(it)) pictures += reader.delivered to picture }
        }
        assertEquals(0, reader.started)
        assertEquals(0, reader.delivered)
        for (number in 1L..20L) {
            note { reader.renderPipelined(frame(number), draws, Overlays(), it) }
            assertEquals(number, reader.started)
            if (number % 3 == 0L) note(reader::takeReady)
        }
        note(reader::flush)
        assertEquals(20, reader.delivered)
        val numbers = pictures.map { it.first }
        assertEquals(numbers.distinct().sorted(), numbers, "each frame comes once, and later ones later")
        for (number in numbers) expected[number] = reader.picture(frame(number), draws)
        assertEquals(reader.started, reader.delivered, "a frame that is waited for is there at once")
        for ((number, picture) in pictures) assertEquals(0, picture.differenceTo(expected.getValue(number)), "frame $number")
    }

    private fun withSquare(test: (FrameReader) -> Unit) = withRenderer { renderer ->
        square(size = 0.5f).data { renderer.setMesh(1, it) }
        FrameReader(renderer).use(test)
    }
}
