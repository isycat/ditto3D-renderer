package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr

internal class NativeBuffer(val wgpu: WGPUBuffer, override val bytes: Long) : GpuBuffer {
    /** Frees the memory now. wgpu first finishes what still uses it. */
    override fun close() {
        wgpuBufferDestroy(wgpu)
        wgpuBufferRelease(wgpu)
    }
}

internal val GpuBuffer.wgpu: WGPUBuffer get() = (this as NativeBuffer).wgpu

internal class NativeTexture(val wgpu: WGPUTexture, override val spec: GpuTextureSpec) : GpuTexture {
    private val levels = arrayOfNulls<NativeView>(spec.levels)

    override val view = createView(first = 0, count = spec.levels)

    override fun level(level: Int): GpuView = levels[level] ?: createView(level, count = 1).also { levels[level] = it }

    private fun createView(first: Int, count: Int): NativeView = memScoped {
        val descriptor = alloc<WGPUTextureViewDescriptor>()
        descriptor.format = spec.format.wgpu
        descriptor.dimension = WGPUTextureViewDimension_2D
        descriptor.baseMipLevel = first.convert()
        descriptor.mipLevelCount = count.convert()
        descriptor.arrayLayerCount = 1u
        descriptor.aspect = WGPUTextureAspect_All
        NativeView(checkNotNull(wgpuTextureCreateView(wgpu, descriptor.ptr)))
    }

    override fun close() {
        for (level in levels) if (level != null) wgpuTextureViewRelease(level.wgpu)
        wgpuTextureViewRelease(view.wgpu)
        wgpuTextureDestroy(wgpu)
        wgpuTextureRelease(wgpu)
    }
}

internal class NativeView(val wgpu: WGPUTextureView) : GpuView

internal val GpuView.wgpu: WGPUTextureView get() = (this as NativeView).wgpu

internal class NativeSampler(val wgpu: WGPUSampler) : GpuSampler

internal class NativeLayout(val group: WGPUBindGroupLayout, val pipeline: WGPUPipelineLayout) : GpuLayout

internal class NativeBindings(val wgpu: WGPUBindGroup) : GpuBindings {
    override fun close(): Unit = wgpuBindGroupRelease(wgpu)
}

internal class NativeShader(val wgpu: WGPUShaderModule) : GpuShader

internal class NativePipeline(val wgpu: WGPURenderPipeline) : GpuPipeline
