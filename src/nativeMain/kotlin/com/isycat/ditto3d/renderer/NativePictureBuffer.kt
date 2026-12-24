package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.readValue
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import platform.posix.memcpy

internal class NativePictureBuffer(private val buffer: NativeBuffer, onMapped: (Boolean) -> Unit) : PictureBuffer {
    private val onMapped = StableRef.create(onMapped)

    override fun record(encoder: GpuEncoder, picture: GpuTexture, rowBytes: Int): Unit =
        (encoder as NativeEncoder).copy(picture, buffer, rowBytes)

    override fun map(): Unit = memScoped {
        val callback = alloc<WGPUBufferMapCallbackInfo>()
        callback.mode = WGPUCallbackMode_AllowProcessEvents
        callback.userdata1 = onMapped.asCPointer()
        callback.callback = staticCFunction { status, _, userData, _ ->
            userData!!.asStableRef<(Boolean) -> Unit>().get()(status == WGPUMapAsyncStatus_Success)
        }
        wgpuBufferMapAsync(buffer.wgpu, WGPUMapMode_Read, 0u, buffer.bytes.convert(), callback.readValue())
    }

    override fun copyTo(target: PixelTarget, targetRowBytes: Int, rowBytes: Int, height: Int) {
        val from = checkNotNull(wgpuBufferGetConstMappedRange(buffer.wgpu, 0u, buffer.bytes.convert())).reinterpret<ByteVar>()
        if (targetRowBytes == rowBytes) {
            memcpy(target.pointer, from, buffer.bytes.convert())
        } else {
            val to = target.pointer.reinterpret<ByteVar>()
            for (y in 0L until height) memcpy(to + y * targetRowBytes, from + y * rowBytes, targetRowBytes.convert())
        }
    }

    override fun unmap(): Unit = wgpuBufferUnmap(buffer.wgpu)

    override fun close() {
        buffer.close()
        onMapped.dispose()
    }
}
