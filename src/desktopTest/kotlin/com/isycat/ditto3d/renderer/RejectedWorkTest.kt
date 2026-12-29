package com.isycat.ditto3d.renderer

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RejectedWorkTest {
    @Test
    fun workTheGpuCannotDoIsToldAndTheProgramGoesOn() {
        val rejected = mutableListOf<String>()
        val renderer = Renderer.open(samples = 1) { rejected += it } ?: return println("Skipped: there is no Vulkan or Metal here")
        renderer.use {
            val gpu = renderer.gpu
            val picture = gpu.texture(GpuTextureSpec("picture", 8, 8, GpuFormat.BGRA8, target = true))
            val tooLarge = gpu.buffer("too large", 1L shl 50, GpuBufferUse.VERTICES)
            assertEquals(1, rejected.size)
            val encoder = gpu.encoder()
            encoder.pass(GpuPassSpec("too large", picture.view, clear = FloatArray(4))) { vertices(tooLarge) }
            encoder.submit()
            assertTrue(rejected.size > 1, "handing over the work was rejected too")
            tooLarge.close()
            picture.close()
        }
        withRenderer { next ->
            square(size = 0.5f).data { next.setMesh(1, it) }
            FrameReader(next).use { it.picture(flatFrame(), listOf(MeshDraw(1))) }
        }
    }
}
