package com.isycat.ditto3d.renderer

import java.lang.foreign.ValueLayout.JAVA_INT
import kotlin.test.Test
import kotlin.test.assertEquals

class JvmLevelsTest {
    @Test
    fun manyThreadsCanReadAnImageThatBelongsToOne() {
        val size = 2048
        val spec = GpuTextureSpec("texture", size, size, GpuFormat.BGRA8, levels = 2)
        val image = IntArray(size * size) { if (it / size % 2 == 0) 0x10203040 else 0x30405060 }
        var sent = 0
        image.view { view ->
            JvmLevels(spec) { level, area, smaller ->
                sent++
                assertEquals(1, level)
                assertEquals(Area(0, 0, size / 2, size / 2), area)
                assertEquals(setOf(0x20304050), smaller.segment.toArray(JAVA_INT).toSet())
            }.update(view, listOf(Area(0, 0, size, size)))
        }
        assertEquals(1, sent)
    }
}
