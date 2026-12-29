package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.WGPUGlobalReport_SIZE
import com.isycat.ditto3d.renderer.wgpu.WGPURegistryReport_SIZE
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_LONG
import java.lang.invoke.MethodHandle
import kotlin.io.path.Path
import kotlin.io.path.exists
import kotlin.io.path.readText

internal actual class HeldObjects actual constructor(renderer: Renderer) : AutoCloseable {
    private val instance = (renderer.gpu as JvmGpu).instance.also { ADD_REF.invokeExact(it) }

    actual fun count(): Long = scoped {
        val report: MemorySegment = struct(WGPUGlobalReport_SIZE)
        GENERATE_REPORT.invokeExact(instance, report)
        // The first number of each kind says how many there are.
        (0 until WGPUGlobalReport_SIZE step WGPURegistryReport_SIZE).sumOf { report.get(JAVA_LONG, it) }
    }

    actual override fun close(): Unit = Wgpu.instanceRelease(instance)

    private companion object {
        val ADD_REF = function("wgpuInstanceAddRef", FunctionDescriptor.ofVoid(JAVA_LONG))
        val GENERATE_REPORT = function("wgpuGenerateReport", FunctionDescriptor.ofVoid(JAVA_LONG, ADDRESS))
    }
}

internal actual fun Renderer.loseDevice() {
    function("wgpuDeviceDestroy", FunctionDescriptor.ofVoid(JAVA_LONG)).invokeExact((gpu as JvmGpu).device)
}

private fun function(name: String, type: FunctionDescriptor): MethodHandle =
    Linker.nativeLinker().downcallHandle(WgpuLibrary.symbols.find(name).orElseThrow(), type)

internal actual fun processUse(): ProcessUse? = Path("/proc/self/status").takeIf { it.exists() }?.let { ProcessUse.of(it.readText()) }
