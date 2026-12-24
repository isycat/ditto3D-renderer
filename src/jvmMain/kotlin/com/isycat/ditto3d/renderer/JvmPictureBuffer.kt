package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType

internal class JvmPictureBuffer(private val buffer: JvmBuffer, private val onMapped: (Boolean) -> Unit) : PictureBuffer {
    private val memory = Arena.ofShared()
    private val callback = memory.struct(WGPUBufferMapCallbackInfo_SIZE).also {
        val type = MethodType.methodType(Void.TYPE, Int::class.java, MemorySegment::class.java, Long::class.java, Long::class.java)
        it[WGPUBufferMapCallbackInfo_mode] = WGPUCallbackMode_AllowProcessEvents
        it[WGPUBufferMapCallbackInfo_callback] =
            Wgpu.callback(MethodHandles.lookup().bind(this, "mapped", type), Wgpu.MAP_CALLBACK, memory)
    }

    override fun record(encoder: GpuEncoder, picture: GpuTexture, rowBytes: Int): Unit =
        (encoder as JvmEncoder).copy(picture, buffer, rowBytes)

    override fun map() {
        Wgpu.bufferMapAsync(buffer.wgpu, WGPUMapMode_Read, 0, buffer.bytes, callback)
    }

    @Suppress("unused", "UNUSED_PARAMETER") // wgpu calls it.
    private fun mapped(status: Int, message: MemorySegment, userData1: Long, userData2: Long): Unit =
        onMapped(status == WGPUMapAsyncStatus_Success)

    override fun copyTo(target: PixelTarget, targetRowBytes: Int, rowBytes: Int, height: Int) {
        val from = MemorySegment.ofAddress(Wgpu.bufferGetConstMappedRange(buffer.wgpu, 0, buffer.bytes).orFail()).reinterpret(buffer.bytes)
        if (targetRowBytes == rowBytes) {
            MemorySegment.copy(from, 0, target.segment, 0, buffer.bytes)
        } else {
            for (y in 0L until height) {
                MemorySegment.copy(from, y * rowBytes, target.segment, y * targetRowBytes, targetRowBytes.toLong())
            }
        }
    }

    override fun unmap(): Unit = Wgpu.bufferUnmap(buffer.wgpu)

    override fun close() {
        buffer.close()
        memory.close()
    }
}
