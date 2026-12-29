package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType

public actual fun Renderer.Companion.open(onError: (String) -> Unit): Renderer? = open(samples = null, onError)

internal actual fun Renderer.Companion.open(samples: Int?, onError: (String) -> Unit): Renderer? = jvmGpu(samples, onError)?.let(::Renderer)

internal fun jvmGpu(samples: Int?, onError: (String) -> Unit): JvmGpu? = if (WgpuLibrary.isAvailable) {
    scoped {
        gpu(samples, onError)
    }
} else {
    null
}

private fun Arena.gpu(wanted: Int?, onError: (String) -> Unit): JvmGpu? {
    val options = struct(WGPUInstanceExtras_SIZE)
    options[WGPUInstanceExtras_chain + WGPUChainedStruct_sType] = WGPUSType_InstanceExtras
    options[WGPUInstanceExtras_backends] = WGPUInstanceBackend_Vulkan or WGPUInstanceBackend_Metal
    val descriptor = struct(WGPUInstanceDescriptor_SIZE)
    descriptor[WGPUInstanceDescriptor_nextInChain] = options
    val instance = Wgpu.createInstance(descriptor).orFail()
    val adapter = adapter(instance, onProcessor = false) ?: adapter(instance, onProcessor = true)
    if (adapter == null) {
        Wgpu.instanceRelease(instance)
        return null
    }
    val info = struct(WGPUAdapterInfo_SIZE)
    Wgpu.adapterGetInfo(adapter, info)
    val api = if (info.get(JAVA_INT, WGPUAdapterInfo_backendType) == WGPUBackendType_Metal) "Metal" else "Vulkan"
    val name = "$api (${info.text(WGPUAdapterInfo_device)})"
    val samples = wanted ?: if (info.get(JAVA_INT, WGPUAdapterInfo_adapterType) == WGPUAdapterType_CPU) 1 else SAMPLES
    Wgpu.adapterInfoFreeMembers(info)
    val memory = Arena.ofShared()
    val answer = device(adapter, onError, memory)
    if (answer.status != WGPURequestDeviceStatus_Success) {
        Wgpu.adapterRelease(adapter)
        Wgpu.instanceRelease(instance)
        memory.close()
        error("The GPU cannot be used: ${answer.message}")
    }
    return JvmGpu(instance, adapter, answer.value, name, samples, memory)
}

private fun Arena.adapter(instance: Long, onProcessor: Boolean): Long? {
    val options = struct(WGPURequestAdapterOptions_SIZE)
    options[WGPURequestAdapterOptions_featureLevel] = WGPUFeatureLevel_Core
    options[WGPURequestAdapterOptions_powerPreference] =
        if (onProcessor) WGPUPowerPreference_LowPower else WGPUPowerPreference_HighPerformance
    options[WGPURequestAdapterOptions_forceFallbackAdapter] = if (onProcessor) 1 else 0
    val answer = Answer()
    Wgpu.instanceRequestAdapter(instance, options, request(answer))
    return answer.value.takeIf { answer.status == WGPURequestAdapterStatus_Success }
}

/** [memory] stays open for as long as the device is used, because wgpu may report an error at any time. */
private fun Arena.device(adapter: Long, onError: (String) -> Unit, memory: Arena): Answer {
    val limits = struct(WGPULimits_SIZE)
    Wgpu.adapterGetLimits(adapter, limits)
    val descriptor = struct(WGPUDeviceDescriptor_SIZE)
    descriptor[WGPUDeviceDescriptor_requiredLimits] = limits
    val told = MethodType.methodType(
        Void.TYPE,
        Long::class.java,
        Int::class.java,
        MemorySegment::class.java,
        Long::class.java,
        Long::class.java,
    )
    // Both kinds of callback are given the same: the device, a number for the kind, and the message.
    val callback = Wgpu.callback(MethodHandles.lookup().bind(ErrorCallback(onError), "told", told), Wgpu.ERROR_CALLBACK, memory)
    descriptor[WGPUDeviceDescriptor_uncapturedErrorCallbackInfo + WGPUUncapturedErrorCallbackInfo_callback] = callback
    descriptor[WGPUDeviceDescriptor_deviceLostCallbackInfo + WGPUDeviceLostCallbackInfo_mode] = WGPUCallbackMode_AllowSpontaneous
    descriptor[WGPUDeviceDescriptor_deviceLostCallbackInfo + WGPUDeviceLostCallbackInfo_callback] = callback
    val answer = Answer()
    Wgpu.adapterRequestDevice(adapter, descriptor, request(answer))
    return answer
}

/** A callback info that hands the result of a request to [answer]. wgpu calls it before the request returns. */
private fun Arena.request(answer: Answer): MemorySegment {
    val given = MethodType.methodType(
        Void.TYPE,
        Int::class.java,
        Long::class.java,
        MemorySegment::class.java,
        Long::class.java,
        Long::class.java,
    )
    val callback = struct(WGPURequestAdapterCallbackInfo_SIZE)
    callback[WGPURequestAdapterCallbackInfo_mode] = WGPUCallbackMode_AllowSpontaneous
    callback[WGPURequestAdapterCallbackInfo_callback] =
        Wgpu.callback(MethodHandles.lookup().bind(answer, "given", given), Wgpu.REQUEST_CALLBACK, this)
    return callback
}

private class Answer {
    var status = 0
    var value = 0L
    var message = ""

    @Suppress("unused", "UNUSED_PARAMETER") // wgpu calls it.
    fun given(status: Int, value: Long, message: MemorySegment, userData1: Long, userData2: Long) {
        this.status = status
        this.value = value
        this.message = message.text()
    }
}

private class ErrorCallback(private val onError: (String) -> Unit) {
    /** An exception must not reach wgpu, because that would end the whole process. */
    @Suppress("unused", "UNUSED_PARAMETER", "TooGenericExceptionCaught") // wgpu calls it.
    fun told(device: Long, type: Int, message: MemorySegment, userData1: Long, userData2: Long) {
        try {
            onError(message.text())
        } catch (e: Throwable) {
            Thread.currentThread().let { it.uncaughtExceptionHandler.uncaughtException(it, e) }
        }
    }
}

private const val SAMPLES = 4
