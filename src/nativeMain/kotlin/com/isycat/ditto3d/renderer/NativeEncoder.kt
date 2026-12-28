package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value

internal class NativeEncoder(private val encoder: WGPUCommandEncoder, private val queue: WGPUQueue) : GpuEncoder {
    override fun pass(spec: GpuPassSpec): GpuPass = memScoped {
        val colour = alloc<WGPURenderPassColorAttachment>()
        colour.view = spec.colour?.wgpu
        colour.depthSlice = WGPU_DEPTH_SLICE_UNDEFINED
        colour.resolveTarget = spec.resolve?.wgpu
        colour.loadOp = if (spec.clear == null) WGPULoadOp_Load else WGPULoadOp_Clear
        colour.storeOp = if (spec.resolve == null || spec.keepsColour) WGPUStoreOp_Store else WGPUStoreOp_Discard
        spec.clear?.let {
            colour.clearValue.r = it[0].toDouble()
            colour.clearValue.g = it[1].toDouble()
            colour.clearValue.b = it[2].toDouble()
            colour.clearValue.a = it[3].toDouble()
        }
        val descriptor = alloc<WGPURenderPassDescriptor>()
        text(descriptor.label, spec.label)
        descriptor.colorAttachmentCount = if (spec.colour == null) 0u else 1u
        descriptor.colorAttachments = colour.ptr
        spec.depth?.let {
            val depth = alloc<WGPURenderPassDepthStencilAttachment>()
            depth.view = it.wgpu
            depth.depthLoadOp = if (spec.clearsDepth) WGPULoadOp_Clear else WGPULoadOp_Load
            depth.depthStoreOp = if (spec.keepsDepth) WGPUStoreOp_Store else WGPUStoreOp_Discard
            depth.depthClearValue = 1f
            descriptor.depthStencilAttachment = depth.ptr
        }
        NativePass(checkNotNull(wgpuCommandEncoderBeginRenderPass(encoder, descriptor.ptr)))
    }

    /** Copies all of [texture] into [buffer], with rows of [rowBytes]. */
    fun copy(texture: GpuTexture, buffer: NativeBuffer, rowBytes: Int): Unit = memScoped {
        val from = alloc<WGPUTexelCopyTextureInfo>()
        from.texture = (texture as NativeTexture).wgpu
        from.aspect = WGPUTextureAspect_All
        val to = alloc<WGPUTexelCopyBufferInfo>()
        to.buffer = buffer.wgpu
        to.layout.bytesPerRow = rowBytes.convert()
        to.layout.rowsPerImage = texture.spec.height.convert()
        val size = alloc<WGPUExtent3D>()
        size.width = texture.spec.width.convert()
        size.height = texture.spec.height.convert()
        size.depthOrArrayLayers = 1u
        wgpuCommandEncoderCopyTextureToBuffer(encoder, from.ptr, to.ptr, size.ptr)
    }

    override fun submit(): Unit = memScoped {
        val commands = checkNotNull(wgpuCommandEncoderFinish(encoder, null))
        wgpuQueueSubmit(queue, 1u, alloc<WGPUCommandBufferVar>().also { it.value = commands }.ptr)
        wgpuCommandBufferRelease(commands)
        wgpuCommandEncoderRelease(encoder)
    }
}

internal class NativePass(private val pass: WGPURenderPassEncoder) : GpuPass {
    private val offsets = UIntArray(1)

    override fun pipeline(pipeline: GpuPipeline): Unit = wgpuRenderPassEncoderSetPipeline(pass, (pipeline as NativePipeline).wgpu)

    override fun bindings(bindings: GpuBindings, offset: Int, group: Int) {
        val bound = (bindings as NativeBindings).wgpu
        if (offset == GpuPass.NO_UNIFORMS) {
            wgpuRenderPassEncoderSetBindGroup(pass, group.convert(), bound, 0u, null)
            return
        }
        offsets[0] = offset.toUInt()
        offsets.usePinned { wgpuRenderPassEncoderSetBindGroup(pass, group.convert(), bound, 1u, it.addressOf(0)) }
    }

    override fun vertices(buffer: GpuBuffer): Unit = wgpuRenderPassEncoderSetVertexBuffer(pass, 0u, buffer.wgpu, 0u, WGPU_WHOLE_SIZE)

    override fun indices(buffer: GpuBuffer): Unit =
        wgpuRenderPassEncoderSetIndexBuffer(pass, buffer.wgpu, WGPUIndexFormat_Uint32, 0u, WGPU_WHOLE_SIZE)

    override fun scissor(area: Area): Unit = wgpuRenderPassEncoderSetScissorRect(
        pass,
        area.x.convert(),
        area.y.convert(),
        area.width.convert(),
        area.height.convert(),
    )

    override fun draw(vertexCount: Int): Unit = wgpuRenderPassEncoderDraw(pass, vertexCount.convert(), 1u, 0u, 0u)

    override fun drawIndexed(indexCount: Int, firstIndex: Int): Unit =
        wgpuRenderPassEncoderDrawIndexed(pass, indexCount.convert(), 1u, firstIndex.convert(), 0, 0u)

    override fun end() {
        wgpuRenderPassEncoderEnd(pass)
        wgpuRenderPassEncoderRelease(pass)
    }
}
