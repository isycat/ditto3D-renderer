package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.wgpuDeviceDestroy
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class LostDeviceTest {
    @Test
    fun aLostDeviceIsToldAndAnotherRendererDraws() {
        val told = mutableListOf<String>()
        val renderer = Renderer.open { told += it } ?: return println("Skipped: there is no Vulkan or Metal here")
        val draws = listOf(MeshDraw(1))
        renderer.use {
            FrameReader(renderer).use { reader ->
                square(size = 0.5f).data { renderer.setMesh(1, it) }
                reader.picture(flatFrame(), draws)
                assertTrue(told.isEmpty(), "$told")
                wgpuDeviceDestroy((renderer.gpu as NativeGpu).device)
                assertFailsWith<IllegalStateException> { reader.picture(flatFrame(), draws) }
                assertTrue(told.isNotEmpty())
            }
        }
        withRenderer { next ->
            square(size = 0.5f).data { next.setMesh(1, it) }
            FrameReader(next).use { it.picture(flatFrame(), draws) }
        }
    }
}
