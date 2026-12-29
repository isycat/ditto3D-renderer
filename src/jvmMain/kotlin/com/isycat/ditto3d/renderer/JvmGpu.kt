package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.JAVA_FLOAT
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.foreign.ValueLayout.JAVA_LONG
import java.lang.foreign.ValueLayout.JAVA_SHORT

/** WebGPU through wgpu, on Vulkan or Metal. It closes [memory] last. */
internal class JvmGpu(
    val instance: Long,
    private val adapter: Long,
    val device: Long,
    override val name: String,
    override val samples: Int,
    private val memory: Arena,
) : DesktopGpu {
    private val queue = Wgpu.deviceGetQueue(device).orFail()

    /** Releases what lasts until [close]. A single one of wgpu's objects that is left keeps the whole device in memory. */
    private val releases = ArrayList<() -> Unit>()
    private val uniformsOffset = memory.allocate(JAVA_INT)

    /** Where arrays are copied to on their way to wgpu, which cannot read the Java heap. */
    private var staging = MemorySegment.NULL

    override fun buffer(label: String, bytes: Long, use: GpuBufferUse): JvmBuffer = buffer(
        label,
        bytes,
        WGPUBufferUsage_CopyDst or when (use) {
            GpuBufferUse.VERTICES -> WGPUBufferUsage_Vertex
            GpuBufferUse.INDICES -> WGPUBufferUsage_Index
            GpuBufferUse.UNIFORMS -> WGPUBufferUsage_Uniform
        },
    )

    private fun buffer(label: String, bytes: Long, usage: Long): JvmBuffer = scoped {
        val descriptor = struct(WGPUBufferDescriptor_SIZE)
        text(descriptor, WGPUBufferDescriptor_label, label)
        descriptor[WGPUBufferDescriptor_usage] = usage
        descriptor[WGPUBufferDescriptor_size] = bytes
        JvmBuffer(Wgpu.deviceCreateBuffer(device, descriptor).orFail(), bytes)
    }

    override fun write(buffer: GpuBuffer, offset: Long, data: MemoryView, start: Long, bytes: Long): Unit =
        Wgpu.queueWriteBuffer(queue, buffer.wgpu, offset, data.segment.asSlice(start, bytes), bytes)

    override fun write(buffer: GpuBuffer, data: IntArray, count: Int) {
        if (count == 0) return
        val copy = staging(count * 4L)
        MemorySegment.copy(data, 0, copy, JAVA_INT, 0, count)
        Wgpu.queueWriteBuffer(queue, buffer.wgpu, 0, copy, count * 4L)
    }

    override fun write(buffer: GpuBuffer, data: FloatArray) {
        if (data.isEmpty()) return
        val copy = staging(data.size * 4L)
        MemorySegment.copy(data, 0, copy, JAVA_FLOAT, 0, data.size)
        Wgpu.queueWriteBuffer(queue, buffer.wgpu, 0, copy, data.size * 4L)
    }

    private fun staging(bytes: Long): MemorySegment {
        if (staging.byteSize() < bytes) staging = Arena.ofAuto().allocate(maxOf(bytes, staging.byteSize() * 2), Long.SIZE_BYTES.toLong())
        return staging
    }

    override fun texture(spec: GpuTextureSpec): GpuTexture = scoped {
        val descriptor = struct(WGPUTextureDescriptor_SIZE)
        text(descriptor, WGPUTextureDescriptor_label, spec.label)
        descriptor[WGPUTextureDescriptor_usage] = when {
            spec.samples > 1 || spec.format == GpuFormat.DEPTH24 ->
                WGPUTextureUsage_RenderAttachment or (if (spec.sampled) WGPUTextureUsage_TextureBinding else 0)

            else ->
                WGPUTextureUsage_CopyDst or WGPUTextureUsage_CopySrc or
                    (if (spec.target) WGPUTextureUsage_RenderAttachment else 0) or
                    (if (spec.sampled) WGPUTextureUsage_TextureBinding else 0)
        }
        descriptor[WGPUTextureDescriptor_dimension] = WGPUTextureDimension_2D
        descriptor[WGPUTextureDescriptor_size + WGPUExtent3D_width] = spec.width
        descriptor[WGPUTextureDescriptor_size + WGPUExtent3D_height] = spec.height
        descriptor[WGPUTextureDescriptor_size + WGPUExtent3D_depthOrArrayLayers] = 1
        descriptor[WGPUTextureDescriptor_format] = spec.format.wgpu
        descriptor[WGPUTextureDescriptor_mipLevelCount] = spec.levels
        descriptor[WGPUTextureDescriptor_sampleCount] = spec.samples
        JvmTexture(Wgpu.deviceCreateTexture(device, descriptor).orFail(), spec)
    }

    override fun levels(texture: GpuTexture): GpuLevels = JvmLevels(texture.spec) { level, area, image ->
        write(texture, level, area, image)
    }

    override fun write(texture: GpuTexture, area: Area, image: MemoryView): Unit = write(texture, level = 0, area, image)

    override fun write(texture: GpuTexture, level: Int, texels: IntArray) {
        val bytes = texels.size * 4L
        val copy = staging(bytes)
        MemorySegment.copy(texels, 0, copy, JAVA_INT, 0, texels.size)
        write(texture, level, texture.spec.whole(level), copy.asSlice(0, bytes))
    }

    private fun write(texture: GpuTexture, level: Int, area: Area, image: MemoryView) {
        val stride = texture.spec.stride(level)
        val bytes = (area.height - 1) * stride + area.width * 4L
        write(texture, level, area, image.segment.asSlice(area.y * stride + area.x * 4L, bytes))
    }

    private fun write(texture: GpuTexture, level: Int, area: Area, from: MemorySegment): Unit = scoped {
        val place = struct(WGPUTexelCopyTextureInfo_SIZE)
        place[WGPUTexelCopyTextureInfo_texture] = (texture as JvmTexture).wgpu
        place[WGPUTexelCopyTextureInfo_mipLevel] = level
        place[WGPUTexelCopyTextureInfo_origin + WGPUOrigin3D_x] = area.x
        place[WGPUTexelCopyTextureInfo_origin + WGPUOrigin3D_y] = area.y
        place[WGPUTexelCopyTextureInfo_aspect] = WGPUTextureAspect_All
        val rows = struct(WGPUTexelCopyBufferLayout_SIZE)
        rows[WGPUTexelCopyBufferLayout_bytesPerRow] = texture.spec.stride(level).toInt()
        rows[WGPUTexelCopyBufferLayout_rowsPerImage] = area.height
        val size = struct(WGPUExtent3D_SIZE)
        size[WGPUExtent3D_width] = area.width
        size[WGPUExtent3D_height] = area.height
        size[WGPUExtent3D_depthOrArrayLayers] = 1
        Wgpu.queueWriteTexture(queue, place, from, from.byteSize(), rows, size)
    }

    override fun sampler(repeats: Boolean, anisotropy: Int): GpuSampler = scoped {
        val descriptor = struct(WGPUSamplerDescriptor_SIZE)
        val outside = if (repeats) WGPUAddressMode_Repeat else WGPUAddressMode_ClampToEdge
        descriptor[WGPUSamplerDescriptor_addressModeU] = outside
        descriptor[WGPUSamplerDescriptor_addressModeV] = outside
        descriptor[WGPUSamplerDescriptor_addressModeW] = outside
        descriptor[WGPUSamplerDescriptor_magFilter] = WGPUFilterMode_Linear
        descriptor[WGPUSamplerDescriptor_minFilter] = WGPUFilterMode_Linear
        descriptor[WGPUSamplerDescriptor_mipmapFilter] = WGPUMipmapFilterMode_Linear
        descriptor[WGPUSamplerDescriptor_lodMaxClamp] = 32f
        descriptor.set(JAVA_SHORT, WGPUSamplerDescriptor_maxAnisotropy, anisotropy.toShort())
        val sampler = Wgpu.deviceCreateSampler(device, descriptor).orFail()
        releases += { Wgpu.samplerRelease(sampler) }
        JvmSampler(sampler)
    }

    override fun layout(label: String, vararg slots: GpuSlot, after: GpuLayout?): GpuLayout = scoped {
        val entries = struct(WGPUBindGroupLayoutEntry_SIZE * slots.size)
        slots.forEachIndexed { index, slot ->
            val entry = entries.asSlice(index * WGPUBindGroupLayoutEntry_SIZE, WGPUBindGroupLayoutEntry_SIZE)
            entry[WGPUBindGroupLayoutEntry_binding] = index
            when (slot) {
                is GpuSlot.Uniforms -> {
                    entry[WGPUBindGroupLayoutEntry_visibility] = stages(vertexToo = true)
                    entry[WGPUBindGroupLayoutEntry_buffer + WGPUBufferBindingLayout_type] = WGPUBufferBindingType_Uniform
                    entry[WGPUBindGroupLayoutEntry_buffer + WGPUBufferBindingLayout_hasDynamicOffset] = 1
                    entry[WGPUBindGroupLayoutEntry_buffer + WGPUBufferBindingLayout_minBindingSize] = slot.bytes.toLong()
                }

                is GpuSlot.Sampler -> {
                    entry[WGPUBindGroupLayoutEntry_visibility] = stages(slot.inVertexStage)
                    entry[WGPUBindGroupLayoutEntry_sampler + WGPUSamplerBindingLayout_type] = WGPUSamplerBindingType_Filtering
                }

                is GpuSlot.Texture -> {
                    entry[WGPUBindGroupLayoutEntry_visibility] = stages(slot.inVertexStage)
                    entry[WGPUBindGroupLayoutEntry_texture + WGPUTextureBindingLayout_sampleType] = WGPUTextureSampleType_Float
                    entry[WGPUBindGroupLayoutEntry_texture + WGPUTextureBindingLayout_viewDimension] = WGPUTextureViewDimension_2D
                }

                GpuSlot.Depths -> {
                    entry[WGPUBindGroupLayoutEntry_visibility] = stages(vertexToo = false)
                    entry[WGPUBindGroupLayoutEntry_texture + WGPUTextureBindingLayout_sampleType] = WGPUTextureSampleType_Depth
                    entry[WGPUBindGroupLayoutEntry_texture + WGPUTextureBindingLayout_viewDimension] = WGPUTextureViewDimension_2D
                    entry[WGPUBindGroupLayoutEntry_texture + WGPUTextureBindingLayout_multisampled] = if (samples > 1) 1 else 0
                }
            }
        }
        val group = struct(WGPUBindGroupLayoutDescriptor_SIZE)
        text(group, WGPUBindGroupLayoutDescriptor_label, label)
        group[WGPUBindGroupLayoutDescriptor_entryCount] = slots.size.toLong()
        group[WGPUBindGroupLayoutDescriptor_entries] = entries
        val groupLayout = Wgpu.deviceCreateBindGroupLayout(device, group).orFail()
        releases += { Wgpu.bindGroupLayoutRelease(groupLayout) }
        val descriptor = struct(WGPUPipelineLayoutDescriptor_SIZE)
        text(descriptor, WGPUPipelineLayoutDescriptor_label, label)
        val groups = listOfNotNull((after as JvmLayout?)?.group, groupLayout)
        descriptor[WGPUPipelineLayoutDescriptor_bindGroupLayoutCount] = groups.size.toLong()
        descriptor[WGPUPipelineLayoutDescriptor_bindGroupLayouts] = groupList(groups)
        val pipelineLayout = Wgpu.deviceCreatePipelineLayout(device, descriptor).orFail()
        releases += { Wgpu.pipelineLayoutRelease(pipelineLayout) }
        JvmLayout(groupLayout, pipelineLayout)
    }

    private fun Arena.groupList(groups: List<Long>): MemorySegment = struct(groups.size.toLong() * Long.SIZE_BYTES).also { list ->
        groups.forEachIndexed { index, group -> list[index.toLong() * Long.SIZE_BYTES] = group }
    }

    private fun stages(vertexToo: Boolean) = if (vertexToo) WGPUShaderStage_Vertex or WGPUShaderStage_Fragment else WGPUShaderStage_Fragment

    override fun bindings(layout: GpuLayout, vararg resources: GpuResource): GpuBindings = scoped {
        val entries = struct(WGPUBindGroupEntry_SIZE * resources.size)
        resources.forEachIndexed { index, resource ->
            val entry = entries.asSlice(index * WGPUBindGroupEntry_SIZE, WGPUBindGroupEntry_SIZE)
            entry[WGPUBindGroupEntry_binding] = index
            when (resource) {
                is GpuResource.Uniforms -> {
                    entry[WGPUBindGroupEntry_buffer] = resource.buffer.wgpu
                    entry[WGPUBindGroupEntry_size] = resource.bytes.toLong()
                }

                is GpuSampler -> entry[WGPUBindGroupEntry_sampler] = (resource as JvmSampler).wgpu

                is GpuView -> entry[WGPUBindGroupEntry_textureView] = resource.wgpu
            }
        }
        val descriptor = struct(WGPUBindGroupDescriptor_SIZE)
        descriptor[WGPUBindGroupDescriptor_layout] = (layout as JvmLayout).group
        descriptor[WGPUBindGroupDescriptor_entryCount] = resources.size.toLong()
        descriptor[WGPUBindGroupDescriptor_entries] = entries
        JvmBindings(Wgpu.deviceCreateBindGroup(device, descriptor).orFail())
    }

    override fun shader(label: String, code: String): GpuShader = scoped {
        val source = struct(WGPUShaderSourceWGSL_SIZE)
        source[WGPUShaderSourceWGSL_chain + WGPUChainedStruct_sType] = WGPUSType_ShaderSourceWGSL
        text(source, WGPUShaderSourceWGSL_code, code)
        val descriptor = struct(WGPUShaderModuleDescriptor_SIZE)
        text(descriptor, WGPUShaderModuleDescriptor_label, label)
        descriptor[WGPUShaderModuleDescriptor_nextInChain] = source
        val shader = Wgpu.deviceCreateShaderModule(device, descriptor).orFail()
        releases += { Wgpu.shaderModuleRelease(shader) }
        JvmShader(shader)
    }

    override fun pipeline(spec: GpuPipelineSpec): GpuPipeline = scoped {
        val shader = (spec.shader as JvmShader).wgpu
        val descriptor = struct(WGPURenderPipelineDescriptor_SIZE)
        text(descriptor, WGPURenderPipelineDescriptor_label, spec.label)
        descriptor[WGPURenderPipelineDescriptor_layout] = (spec.layout as JvmLayout).pipeline
        descriptor[WGPURenderPipelineDescriptor_vertex + WGPUVertexState_module] = shader
        text(descriptor, WGPURenderPipelineDescriptor_vertex + WGPUVertexState_entryPoint, spec.vertexEntry)
        spec.vertices?.let {
            descriptor[WGPURenderPipelineDescriptor_vertex + WGPUVertexState_bufferCount] = 1L
            descriptor[WGPURenderPipelineDescriptor_vertex + WGPUVertexState_buffers] = vertexBuffer(it)
        }
        descriptor[WGPURenderPipelineDescriptor_primitive + WGPUPrimitiveState_topology] =
            if (spec.lines) WGPUPrimitiveTopology_LineList else WGPUPrimitiveTopology_TriangleList
        descriptor[WGPURenderPipelineDescriptor_primitive + WGPUPrimitiveState_frontFace] = WGPUFrontFace_CCW
        descriptor[WGPURenderPipelineDescriptor_primitive + WGPUPrimitiveState_cullMode] =
            if (spec.hidesBacks) WGPUCullMode_Back else WGPUCullMode_None
        spec.depth?.let { descriptor[WGPURenderPipelineDescriptor_depthStencil] = depthState(it) }
        descriptor[WGPURenderPipelineDescriptor_multisample + WGPUMultisampleState_count] = spec.samples
        descriptor[WGPURenderPipelineDescriptor_multisample + WGPUMultisampleState_mask] = ALL_SAMPLES
        val target = struct(WGPUColorTargetState_SIZE)
        spec.colour?.let { target[WGPUColorTargetState_format] = it.wgpu }
        target[WGPUColorTargetState_writeMask] = if (spec.writesColour) WGPUColorWriteMask_All else WGPUColorWriteMask_None
        target[WGPUColorTargetState_blend] = blend(spec.blend)
        val fragment = struct(WGPUFragmentState_SIZE)
        fragment[WGPUFragmentState_module] = shader
        text(fragment, WGPUFragmentState_entryPoint, spec.fragmentEntry)
        fragment[WGPUFragmentState_targetCount] = if (spec.colour == null) 0L else 1L
        fragment[WGPUFragmentState_targets] = target
        descriptor[WGPURenderPipelineDescriptor_fragment] = fragment
        val pipeline = Wgpu.deviceCreateRenderPipeline(device, descriptor).orFail()
        releases += { Wgpu.renderPipelineRelease(pipeline) }
        JvmPipeline(pipeline)
    }

    private fun Arena.vertexBuffer(layout: VertexLayout): MemorySegment {
        val attributes = struct(WGPUVertexAttribute_SIZE * layout.attributes.size)
        layout.attributes.forEachIndexed { index, attribute ->
            val at = index * WGPUVertexAttribute_SIZE
            attributes[at + WGPUVertexAttribute_shaderLocation] = attribute.location
            attributes[at + WGPUVertexAttribute_offset] = attribute.offset.toLong()
            attributes[at + WGPUVertexAttribute_format] = when (attribute.format) {
                VertexFormat.FLOAT -> WGPUVertexFormat_Float32
                VertexFormat.FLOAT2 -> WGPUVertexFormat_Float32x2
                VertexFormat.FLOAT3 -> WGPUVertexFormat_Float32x3
                VertexFormat.FLOAT4 -> WGPUVertexFormat_Float32x4
                VertexFormat.SNORM16_2 -> WGPUVertexFormat_Snorm16x2
                VertexFormat.UNORM8_4 -> WGPUVertexFormat_Unorm8x4
            }
        }
        val buffer = struct(WGPUVertexBufferLayout_SIZE)
        buffer[WGPUVertexBufferLayout_stepMode] = WGPUVertexStepMode_Vertex
        buffer[WGPUVertexBufferLayout_arrayStride] = layout.stride.toLong()
        buffer[WGPUVertexBufferLayout_attributeCount] = layout.attributes.size.toLong()
        buffer[WGPUVertexBufferLayout_attributes] = attributes
        return buffer
    }

    private fun Arena.depthState(depth: GpuDepth): MemorySegment {
        val state = struct(WGPUDepthStencilState_SIZE)
        state[WGPUDepthStencilState_format] = GpuFormat.DEPTH24.wgpu
        state[WGPUDepthStencilState_depthWriteEnabled] = if (depth.writes) WGPUOptionalBool_True else WGPUOptionalBool_False
        state[WGPUDepthStencilState_depthCompare] = when (depth.test) {
            GpuDepthTest.NOT_FARTHER -> WGPUCompareFunction_LessEqual
            GpuDepthTest.SAME -> WGPUCompareFunction_Equal
            GpuDepthTest.NONE -> WGPUCompareFunction_Always
        }
        for (face in listOf(WGPUDepthStencilState_stencilFront, WGPUDepthStencilState_stencilBack)) {
            state[face + WGPUStencilFaceState_compare] = WGPUCompareFunction_Always
            state[face + WGPUStencilFaceState_failOp] = WGPUStencilOperation_Keep
            state[face + WGPUStencilFaceState_depthFailOp] = WGPUStencilOperation_Keep
            state[face + WGPUStencilFaceState_passOp] = WGPUStencilOperation_Keep
        }
        state[WGPUDepthStencilState_depthBias] = depth.bias
        state[WGPUDepthStencilState_depthBiasSlopeScale] = depth.slopeBias
        return state
    }

    private fun Arena.blend(blend: GpuBlend): MemorySegment {
        if (blend == GpuBlend.NONE) return MemorySegment.NULL
        val state = struct(WGPUBlendState_SIZE)
        val (source, target) = when (blend) {
            GpuBlend.BEHIND -> WGPUBlendFactor_OneMinusDstAlpha to WGPUBlendFactor_One
            else -> WGPUBlendFactor_SrcAlpha to WGPUBlendFactor_OneMinusSrcAlpha
        }
        val behind = blend == GpuBlend.BEHIND
        state[WGPUBlendState_color + WGPUBlendComponent_operation] = WGPUBlendOperation_Add
        state[WGPUBlendState_color + WGPUBlendComponent_srcFactor] = source
        state[WGPUBlendState_color + WGPUBlendComponent_dstFactor] = target
        state[WGPUBlendState_alpha + WGPUBlendComponent_operation] = WGPUBlendOperation_Add
        state[WGPUBlendState_alpha + WGPUBlendComponent_srcFactor] = if (behind) source else WGPUBlendFactor_One
        state[WGPUBlendState_alpha + WGPUBlendComponent_dstFactor] = if (behind) target else WGPUBlendFactor_OneMinusSrcAlpha
        return state
    }

    override fun encoder(): JvmEncoder =
        JvmEncoder(Wgpu.deviceCreateCommandEncoder(device, MemorySegment.NULL).orFail(), queue, uniformsOffset)

    override fun pictureBuffer(bytes: Long, onMapped: (Boolean) -> Unit): PictureBuffer =
        JvmPictureBuffer(buffer("picture copy", bytes, WGPUBufferUsage_CopyDst or WGPUBufferUsage_MapRead), onMapped)

    override fun poll(wait: Boolean) {
        Wgpu.devicePoll(device, if (wait) 1 else 0, MemorySegment.NULL)
    }

    override fun close() {
        poll(wait = true)
        releases.forEach { it() }
        Wgpu.queueRelease(queue)
        Wgpu.deviceRelease(device)
        Wgpu.adapterRelease(adapter)
        Wgpu.instanceRelease(instance)
        memory.close()
    }

    private companion object {
        const val ALL_SAMPLES = -1
    }
}

internal val GpuFormat.wgpu: Int
    get() = when (this) {
        GpuFormat.BGRA8 -> WGPUTextureFormat_BGRA8Unorm
        GpuFormat.BGRA8_SRGB -> WGPUTextureFormat_BGRA8UnormSrgb
        GpuFormat.RGBA8 -> WGPUTextureFormat_RGBA8Unorm
        GpuFormat.RGBA8_SRGB -> WGPUTextureFormat_RGBA8UnormSrgb
        GpuFormat.R8 -> WGPUTextureFormat_R8Unorm
        GpuFormat.RGBA16F -> WGPUTextureFormat_RGBA16Float
        GpuFormat.DEPTH24 -> WGPUTextureFormat_Depth24Plus
    }
