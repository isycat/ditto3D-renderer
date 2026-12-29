package com.isycat.ditto3d.renderer

import java.util.concurrent.Executors
import java.util.concurrent.Future
import kotlin.test.Test
import kotlin.test.assertEquals

class CloseOnThreadsTest {
    @Test
    fun renderersOpenDrawAndCloseSideBySide() {
        Executors.newFixedThreadPool(3).use { threads ->
            val work = List(3) {
                threads.submit {
                    repeat(3) {
                        withRenderer { renderer ->
                            square(size = 0.5f).data { renderer.setMesh(1, it) }
                            FrameReader(renderer).use { reader ->
                                val first = reader.picture(flatFrame(), listOf(MeshDraw(1)))
                                assertEquals(0, reader.picture(flatFrame(), listOf(MeshDraw(1))).differenceTo(first))
                            }
                        }
                    }
                }
            }
            work.forEach(Future<*>::get)
        }
    }
}
