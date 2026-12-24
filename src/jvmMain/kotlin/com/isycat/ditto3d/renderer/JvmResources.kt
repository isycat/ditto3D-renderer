package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*

internal class JvmBuffer(val wgpu: Long, override val bytes: Long) : GpuBuffer {
    /** Frees the memory now. wgpu first finishes what still uses it. */
    override fun close() {
        Wgpu.bufferDestroy(wgpu)
        Wgpu.bufferRelease(wgpu)
    }
}

internal val GpuBuffer.wgpu: Long get() = (this as JvmBuffer).wgpu

internal class JvmTexture(val wgpu: Long, override val spec: GpuTextureSpec) : GpuTexture {
    private val levels = arrayOfNulls<JvmView>(spec.levels)

    override val view = createView(first = 0, count = spec.levels)

    override fun level(level: Int): GpuView = levels[level] ?: createView(level, count = 1).also { levels[level] = it }

    private fun createView(first: Int, count: Int): JvmView = scoped {
        val descriptor = struct(WGPUTextureViewDescriptor_SIZE)
        descriptor[WGPUTextureViewDescriptor_format] = spec.format.wgpu
        descriptor[WGPUTextureViewDescriptor_dimension] = WGPUTextureViewDimension_2D
        descriptor[WGPUTextureViewDescriptor_baseMipLevel] = first
        descriptor[WGPUTextureViewDescriptor_mipLevelCount] = count
        descriptor[WGPUTextureViewDescriptor_arrayLayerCount] = 1
        descriptor[WGPUTextureViewDescriptor_aspect] = WGPUTextureAspect_All
        JvmView(Wgpu.textureCreateView(wgpu, descriptor).orFail())
    }

    override fun close() {
        for (level in levels) if (level != null) Wgpu.textureViewRelease(level.wgpu)
        Wgpu.textureViewRelease(view.wgpu)
        Wgpu.textureDestroy(wgpu)
        Wgpu.textureRelease(wgpu)
    }
}

internal class JvmView(val wgpu: Long) : GpuView

internal val GpuView.wgpu: Long get() = (this as JvmView).wgpu

internal class JvmSampler(val wgpu: Long) : GpuSampler

internal class JvmLayout(val group: Long, val pipeline: Long) : GpuLayout

internal class JvmBindings(val wgpu: Long) : GpuBindings {
    override fun close(): Unit = Wgpu.bindGroupRelease(wgpu)
}

internal class JvmShader(val wgpu: Long) : GpuShader

internal class JvmPipeline(val wgpu: Long) : GpuPipeline
