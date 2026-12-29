package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.WGPUGlobalReport
import com.isycat.ditto3d.renderer.wgpu.WGPURegistryReport
import com.isycat.ditto3d.renderer.wgpu.wgpuDeviceDestroy
import com.isycat.ditto3d.renderer.wgpu.wgpuGenerateReport
import com.isycat.ditto3d.renderer.wgpu.wgpuInstanceAddRef
import com.isycat.ditto3d.renderer.wgpu.wgpuInstanceRelease
import kotlinx.cinterop.LongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread

internal actual class HeldObjects actual constructor(renderer: Renderer) : AutoCloseable {
    private val instance = (renderer.gpu as NativeGpu).instance.also { wgpuInstanceAddRef(it) }

    actual fun count(): Long = memScoped {
        val report = alloc<WGPUGlobalReport>()
        wgpuGenerateReport(instance, report.ptr)
        val numbers = report.ptr.reinterpret<LongVar>()
        // The first number of each kind says how many there are.
        val step = sizeOf<WGPURegistryReport>() / Long.SIZE_BYTES
        (0 until sizeOf<WGPUGlobalReport>() / Long.SIZE_BYTES step step).sumOf { numbers[it] }
    }

    actual override fun close(): Unit = wgpuInstanceRelease(instance)
}

internal actual fun Renderer.loseDevice(): Unit = wgpuDeviceDestroy((gpu as NativeGpu).device)

internal actual fun processUse(): ProcessUse? {
    val file = fopen("/proc/self/status", "r") ?: return null
    val bytes = ByteArray(16 * 1024)
    val length = bytes.usePinned { fread(it.addressOf(0), 1u, bytes.size.convert(), file) }
    fclose(file)
    return ProcessUse.of(bytes.decodeToString(endIndex = length.toInt()))
}
