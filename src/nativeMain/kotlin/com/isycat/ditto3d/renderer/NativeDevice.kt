package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.readBytes
import kotlinx.cinterop.readValue
import kotlinx.cinterop.staticCFunction
import kotlinx.cinterop.useContents

public actual fun Renderer.Companion.open(onError: (String) -> Unit): Renderer? = open(samples = null, onError)

internal actual fun Renderer.Companion.open(samples: Int?, onError: (String) -> Unit): Renderer? =
    nativeGpu(samples, onError)?.let(::Renderer)

internal fun nativeGpu(wanted: Int?, onError: (String) -> Unit): NativeGpu? = memScoped {
    val options = alloc<WGPUInstanceExtras>()
    options.chain.sType = WGPUSType_InstanceExtras.convert()
    options.backends = WGPUInstanceBackend_Vulkan or WGPUInstanceBackend_Metal
    val descriptor = alloc<WGPUInstanceDescriptor>()
    descriptor.nextInChain = options.chain.ptr
    val instance = checkNotNull(wgpuCreateInstance(descriptor.ptr))
    val adapter = adapter(instance, onProcessor = false) ?: adapter(instance, onProcessor = true)
    if (adapter == null) {
        wgpuInstanceRelease(instance)
        return null
    }
    val info = alloc<WGPUAdapterInfo>()
    wgpuAdapterGetInfo(adapter, info.ptr)
    val api = if (info.backendType == WGPUBackendType_Metal) "Metal" else "Vulkan"
    val name = "$api (${info.device.text()})"
    val samples = wanted ?: if (info.adapterType == WGPUAdapterType_CPU) 1 else SAMPLES
    wgpuAdapterInfoFreeMembers(info.readValue())
    val told = StableRef.create(onError)
    val answer = device(adapter, told)
    val device = answer.value
    if (device == null) {
        wgpuAdapterRelease(adapter)
        wgpuInstanceRelease(instance)
        told.dispose()
        error("The GPU cannot be used: ${answer.error}")
    }
    NativeGpu(instance, adapter, device, name, samples, told)
}

private fun adapter(instance: WGPUInstance, onProcessor: Boolean): WGPUAdapter? = memScoped {
    val options = alloc<WGPURequestAdapterOptions>()
    options.featureLevel = WGPUFeatureLevel_Core
    options.powerPreference = if (onProcessor) WGPUPowerPreference_LowPower else WGPUPowerPreference_HighPerformance
    options.forceFallbackAdapter = if (onProcessor) 1u else 0u
    val answer = Answer<WGPUAdapter>()
    val reference = StableRef.create(answer)
    val callback = alloc<WGPURequestAdapterCallbackInfo>()
    callback.mode = WGPUCallbackMode_AllowSpontaneous
    callback.userdata1 = reference.asCPointer()
    callback.callback = staticCFunction { status, adapter, _, userData, _ ->
        if (status == WGPURequestAdapterStatus_Success) userData!!.asStableRef<Answer<WGPUAdapter>>().get().value = adapter
    }
    wgpuInstanceRequestAdapter(instance, options.ptr, callback.readValue())
    reference.dispose()
    answer.value
}

private fun device(adapter: WGPUAdapter, onError: StableRef<(String) -> Unit>): Answer<WGPUDevice> = memScoped {
    val limits = alloc<WGPULimits>()
    wgpuAdapterGetLimits(adapter, limits.ptr)
    val descriptor = alloc<WGPUDeviceDescriptor>()
    descriptor.requiredLimits = limits.ptr
    val told = onError.asCPointer()
    descriptor.deviceLostCallbackInfo.mode = WGPUCallbackMode_AllowSpontaneous
    descriptor.deviceLostCallbackInfo.userdata1 = told
    descriptor.deviceLostCallbackInfo.callback = staticCFunction { _, _, message, userData, _ ->
        message.useContents { text() }.let { userData!!.asStableRef<(String) -> Unit>().get()(it) }
    }
    descriptor.uncapturedErrorCallbackInfo.userdata1 = told
    descriptor.uncapturedErrorCallbackInfo.callback = staticCFunction { _, _, message, userData, _ ->
        message.useContents { text() }.let { userData!!.asStableRef<(String) -> Unit>().get()(it) }
    }
    val answer = Answer<WGPUDevice>()
    val reference = StableRef.create(answer)
    val callback = alloc<WGPURequestDeviceCallbackInfo>()
    callback.mode = WGPUCallbackMode_AllowSpontaneous
    callback.userdata1 = reference.asCPointer()
    callback.callback = staticCFunction { status, device, message, userData, _ ->
        val told = userData!!.asStableRef<Answer<WGPUDevice>>().get()
        if (status == WGPURequestDeviceStatus_Success) told.value = device else told.error = message.useContents { text() }
    }
    wgpuAdapterRequestDevice(adapter, descriptor.ptr, callback.readValue())
    reference.dispose()
    answer
}

/** What a callback of wgpu gives back. wgpu calls it before the request returns. */
private class Answer<T : Any> {
    var value: T? = null
    var error: String = ""
}

internal fun WGPUStringView.text(): String = data?.readBytes(length.toInt())?.decodeToString().orEmpty()

private const val SAMPLES = 4
