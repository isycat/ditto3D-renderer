package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.JAVA_LONG

/** [offset] is memory for one number, which each pass uses again and again. */
internal class JvmEncoder(private val encoder: Long, private val queue: Long, private val offset: MemorySegment) : GpuEncoder {
    override fun pass(spec: GpuPassSpec): GpuPass = scoped {
        val colour = struct(WGPURenderPassColorAttachment_SIZE)
        colour[WGPURenderPassColorAttachment_view] = spec.colour?.wgpu ?: 0L
        colour[WGPURenderPassColorAttachment_depthSlice] = WGPU_DEPTH_SLICE_UNDEFINED
        colour[WGPURenderPassColorAttachment_resolveTarget] = spec.resolve?.wgpu ?: 0L
        colour[WGPURenderPassColorAttachment_loadOp] = if (spec.clear == null) WGPULoadOp_Load else WGPULoadOp_Clear
        colour[WGPURenderPassColorAttachment_storeOp] =
            if (spec.resolve == null || spec.keepsColour) WGPUStoreOp_Store else WGPUStoreOp_Discard
        spec.clear?.let {
            colour[WGPURenderPassColorAttachment_clearValue + WGPUColor_r] = it[0].toDouble()
            colour[WGPURenderPassColorAttachment_clearValue + WGPUColor_g] = it[1].toDouble()
            colour[WGPURenderPassColorAttachment_clearValue + WGPUColor_b] = it[2].toDouble()
            colour[WGPURenderPassColorAttachment_clearValue + WGPUColor_a] = it[3].toDouble()
        }
        val descriptor = struct(WGPURenderPassDescriptor_SIZE)
        text(descriptor, WGPURenderPassDescriptor_label, spec.label)
        descriptor[WGPURenderPassDescriptor_colorAttachmentCount] = if (spec.colour == null) 0L else 1L
        descriptor[WGPURenderPassDescriptor_colorAttachments] = colour
        spec.depth?.let {
            val depth = struct(WGPURenderPassDepthStencilAttachment_SIZE)
            depth[WGPURenderPassDepthStencilAttachment_view] = it.wgpu
            depth[WGPURenderPassDepthStencilAttachment_depthLoadOp] = if (spec.clearsDepth) WGPULoadOp_Clear else WGPULoadOp_Load
            depth[WGPURenderPassDepthStencilAttachment_depthStoreOp] = if (spec.keepsDepth) WGPUStoreOp_Store else WGPUStoreOp_Discard
            depth[WGPURenderPassDepthStencilAttachment_depthClearValue] = 1f
            descriptor[WGPURenderPassDescriptor_depthStencilAttachment] = depth
        }
        JvmPass(Wgpu.commandEncoderBeginRenderPass(encoder, descriptor).orFail(), offset)
    }

    /** Copies all of [texture] into [buffer], with rows of [rowBytes]. */
    fun copy(texture: GpuTexture, buffer: JvmBuffer, rowBytes: Int): Unit = scoped {
        val from = struct(WGPUTexelCopyTextureInfo_SIZE)
        from[WGPUTexelCopyTextureInfo_texture] = (texture as JvmTexture).wgpu
        from[WGPUTexelCopyTextureInfo_aspect] = WGPUTextureAspect_All
        val to = struct(WGPUTexelCopyBufferInfo_SIZE)
        to[WGPUTexelCopyBufferInfo_buffer] = buffer.wgpu
        to[WGPUTexelCopyBufferInfo_layout + WGPUTexelCopyBufferLayout_bytesPerRow] = rowBytes
        to[WGPUTexelCopyBufferInfo_layout + WGPUTexelCopyBufferLayout_rowsPerImage] = texture.spec.height
        val size = struct(WGPUExtent3D_SIZE)
        size[WGPUExtent3D_width] = texture.spec.width
        size[WGPUExtent3D_height] = texture.spec.height
        size[WGPUExtent3D_depthOrArrayLayers] = 1
        Wgpu.commandEncoderCopyTextureToBuffer(encoder, from, to, size)
    }

    override fun submit(): Unit = scoped {
        val commands = Wgpu.commandEncoderFinish(encoder, MemorySegment.NULL).orFail()
        Wgpu.queueSubmit(queue, 1, allocateFrom(JAVA_LONG, commands))
        Wgpu.commandBufferRelease(commands)
        Wgpu.commandEncoderRelease(encoder)
    }
}

internal class JvmPass(private val pass: Long, private val offset: MemorySegment) : GpuPass {
    override fun pipeline(pipeline: GpuPipeline): Unit = Wgpu.renderPassEncoderSetPipeline(pass, (pipeline as JvmPipeline).wgpu)

    override fun bindings(bindings: GpuBindings, offset: Int, group: Int) {
        val bound = (bindings as JvmBindings).wgpu
        if (offset == GpuPass.NO_UNIFORMS) {
            Wgpu.renderPassEncoderSetBindGroup(pass, group, bound, 0, MemorySegment.NULL)
            return
        }
        this.offset[0] = offset
        Wgpu.renderPassEncoderSetBindGroup(pass, group, bound, 1, this.offset)
    }

    override fun vertices(buffer: GpuBuffer): Unit = Wgpu.renderPassEncoderSetVertexBuffer(pass, 0, buffer.wgpu, 0, WHOLE_SIZE)

    override fun indices(buffer: GpuBuffer): Unit =
        Wgpu.renderPassEncoderSetIndexBuffer(pass, buffer.wgpu, WGPUIndexFormat_Uint32, 0, WHOLE_SIZE)

    override fun scissor(area: Area): Unit = Wgpu.renderPassEncoderSetScissorRect(pass, area.x, area.y, area.width, area.height)

    override fun draw(vertexCount: Int): Unit = Wgpu.renderPassEncoderDraw(pass, vertexCount, 1, 0, 0)

    override fun drawIndexed(indexCount: Int, firstIndex: Int): Unit =
        Wgpu.renderPassEncoderDrawIndexed(pass, indexCount, 1, firstIndex, 0, 0)

    override fun end() {
        Wgpu.renderPassEncoderEnd(pass)
        Wgpu.renderPassEncoderRelease(pass)
    }

    private companion object {
        /** WGPU_WHOLE_SIZE, the largest unsigned number. */
        const val WHOLE_SIZE = -1L
    }
}
