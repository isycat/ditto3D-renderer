package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.cstr
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned

/** WebGPU through wgpu, on Vulkan or Metal. */
internal class NativeGpu(
    val instance: WGPUInstance,
    private val adapter: WGPUAdapter,
    val device: WGPUDevice,
    override val name: String,
    override val samples: Int,
    /** What wgpu tells errors to. It is let go of last. */
    private val onError: StableRef<(String) -> Unit>,
) : DesktopGpu {
    private val queue = checkNotNull(wgpuDeviceGetQueue(device))

    /** Releases what lasts until [close]. A single one of wgpu's objects that is left keeps the whole device in memory. */
    private val releases = ArrayList<() -> Unit>()

    private val threads = RowThreads()

    override fun buffer(label: String, bytes: Long, use: GpuBufferUse): NativeBuffer = buffer(
        label,
        bytes,
        WGPUBufferUsage_CopyDst or when (use) {
            GpuBufferUse.VERTICES -> WGPUBufferUsage_Vertex
            GpuBufferUse.INDICES -> WGPUBufferUsage_Index
            GpuBufferUse.UNIFORMS -> WGPUBufferUsage_Uniform
        },
    )

    private fun buffer(label: String, bytes: Long, usage: WGPUBufferUsage): NativeBuffer = memScoped {
        val descriptor = alloc<WGPUBufferDescriptor>()
        text(descriptor.label, label)
        descriptor.usage = usage
        descriptor.size = bytes.convert()
        NativeBuffer(checkNotNull(wgpuDeviceCreateBuffer(device, descriptor.ptr)), bytes)
    }

    override fun write(buffer: GpuBuffer, offset: Long, data: MemoryView, start: Long, bytes: Long) {
        require(start + bytes <= data.bytes) { "Reads ${start + bytes} bytes of ${data.bytes}" }
        val from = data.pointer.reinterpret<ByteVar>() + start
        wgpuQueueWriteBuffer(queue, buffer.wgpu, offset.convert(), from, bytes.convert())
    }

    override fun write(buffer: GpuBuffer, data: IntArray, count: Int) {
        if (count == 0) return
        data.usePinned { wgpuQueueWriteBuffer(queue, buffer.wgpu, 0u, it.addressOf(0), (count.toLong() * 4).convert()) }
    }

    override fun write(buffer: GpuBuffer, data: FloatArray) {
        if (data.isEmpty()) return
        data.usePinned { wgpuQueueWriteBuffer(queue, buffer.wgpu, 0u, it.addressOf(0), (data.size.toLong() * 4).convert()) }
    }

    override fun texture(spec: GpuTextureSpec): GpuTexture = memScoped {
        val descriptor = alloc<WGPUTextureDescriptor>()
        text(descriptor.label, spec.label)
        descriptor.usage = WGPUTextureUsage_CopyDst or WGPUTextureUsage_CopySrc or
            (if (spec.target) WGPUTextureUsage_RenderAttachment else 0u) or
            (if (spec.sampled) WGPUTextureUsage_TextureBinding else 0u)
        if (spec.samples > 1 || spec.format == GpuFormat.DEPTH24) {
            descriptor.usage = WGPUTextureUsage_RenderAttachment or (if (spec.sampled) WGPUTextureUsage_TextureBinding else 0u)
        }
        descriptor.dimension = WGPUTextureDimension_2D
        descriptor.size.width = spec.width.convert()
        descriptor.size.height = spec.height.convert()
        descriptor.size.depthOrArrayLayers = 1u
        descriptor.format = spec.format.wgpu
        descriptor.mipLevelCount = spec.levels.convert()
        descriptor.sampleCount = spec.samples.convert()
        NativeTexture(checkNotNull(wgpuDeviceCreateTexture(device, descriptor.ptr)), spec)
    }

    override fun levels(texture: GpuTexture): GpuLevels =
        NativeLevels(texture.spec, threads) { level, area, image -> write(texture, level, area, image) }

    override fun write(texture: GpuTexture, area: Area, image: MemoryView): Unit = write(texture, level = 0, area, image)

    override fun write(texture: GpuTexture, level: Int, texels: IntArray) {
        val area = texture.spec.whole(level)
        texels.usePinned { write(texture, level, area, it.addressOf(0), bytes = texels.size * 4L) }
    }

    private fun write(texture: GpuTexture, level: Int, area: Area, image: MemoryView) {
        val stride = texture.spec.stride(level)
        val start = area.y * stride + area.x * 4L
        val bytes = (area.height - 1) * stride + area.width * 4L
        require(start + bytes <= image.bytes) { "Reads ${start + bytes} bytes of ${image.bytes}" }
        write(texture, level, area, image.pointer.reinterpret<ByteVar>() + start, bytes)
    }

    private fun write(texture: GpuTexture, level: Int, area: Area, from: CPointer<*>?, bytes: Long): Unit = memScoped {
        val place = alloc<WGPUTexelCopyTextureInfo>()
        place.texture = (texture as NativeTexture).wgpu
        place.mipLevel = level.convert()
        place.origin.x = area.x.convert()
        place.origin.y = area.y.convert()
        place.aspect = WGPUTextureAspect_All
        val rows = alloc<WGPUTexelCopyBufferLayout>()
        rows.bytesPerRow = texture.spec.stride(level).convert()
        rows.rowsPerImage = area.height.convert()
        val size = alloc<WGPUExtent3D>()
        size.width = area.width.convert()
        size.height = area.height.convert()
        size.depthOrArrayLayers = 1u
        wgpuQueueWriteTexture(queue, place.ptr, from, bytes.convert(), rows.ptr, size.ptr)
    }

    override fun sampler(repeats: Boolean, anisotropy: Int): GpuSampler = memScoped {
        val descriptor = alloc<WGPUSamplerDescriptor>()
        val outside = if (repeats) WGPUAddressMode_Repeat else WGPUAddressMode_ClampToEdge
        descriptor.addressModeU = outside
        descriptor.addressModeV = outside
        descriptor.addressModeW = outside
        descriptor.magFilter = WGPUFilterMode_Linear
        descriptor.minFilter = WGPUFilterMode_Linear
        descriptor.mipmapFilter = WGPUMipmapFilterMode_Linear
        descriptor.lodMaxClamp = 32f
        descriptor.maxAnisotropy = anisotropy.convert()
        val sampler = checkNotNull(wgpuDeviceCreateSampler(device, descriptor.ptr))
        releases += { wgpuSamplerRelease(sampler) }
        NativeSampler(sampler)
    }

    override fun layout(label: String, vararg slots: GpuSlot, after: GpuLayout?): GpuLayout = memScoped {
        val entries = allocArray<WGPUBindGroupLayoutEntry>(slots.size)
        slots.forEachIndexed { index, slot ->
            val entry = entries[index]
            entry.binding = index.convert()
            when (slot) {
                is GpuSlot.Uniforms -> {
                    entry.visibility = WGPUShaderStage_Vertex or WGPUShaderStage_Fragment
                    entry.buffer.type = WGPUBufferBindingType_Uniform
                    entry.buffer.hasDynamicOffset = 1u
                    entry.buffer.minBindingSize = slot.bytes.convert()
                }

                is GpuSlot.Sampler -> {
                    entry.visibility = stages(slot.inVertexStage)
                    entry.sampler.type = WGPUSamplerBindingType_Filtering
                }

                is GpuSlot.Texture -> {
                    entry.visibility = stages(slot.inVertexStage)
                    entry.texture.sampleType = WGPUTextureSampleType_Float
                    entry.texture.viewDimension = WGPUTextureViewDimension_2D
                }

                GpuSlot.Depths -> {
                    entry.visibility = WGPUShaderStage_Fragment
                    entry.texture.sampleType = WGPUTextureSampleType_Depth
                    entry.texture.viewDimension = WGPUTextureViewDimension_2D
                    entry.texture.multisampled = if (samples > 1) 1u else 0u
                }
            }
        }
        val group = alloc<WGPUBindGroupLayoutDescriptor>()
        text(group.label, label)
        group.entryCount = slots.size.convert()
        group.entries = entries
        val groupLayout = checkNotNull(wgpuDeviceCreateBindGroupLayout(device, group.ptr))
        releases += { wgpuBindGroupLayoutRelease(groupLayout) }
        val descriptor = alloc<WGPUPipelineLayoutDescriptor>()
        text(descriptor.label, label)
        val groups = listOfNotNull((after as NativeLayout?)?.group, groupLayout)
        descriptor.bindGroupLayoutCount = groups.size.convert()
        descriptor.bindGroupLayouts = allocArrayOf(groups)
        val pipelineLayout = checkNotNull(wgpuDeviceCreatePipelineLayout(device, descriptor.ptr))
        releases += { wgpuPipelineLayoutRelease(pipelineLayout) }
        NativeLayout(groupLayout, pipelineLayout)
    }

    private fun stages(vertexToo: Boolean) = if (vertexToo) WGPUShaderStage_Vertex or WGPUShaderStage_Fragment else WGPUShaderStage_Fragment

    override fun bindings(layout: GpuLayout, vararg resources: GpuResource): GpuBindings = memScoped {
        val entries = allocArray<WGPUBindGroupEntry>(resources.size)
        resources.forEachIndexed { index, resource ->
            val entry = entries[index]
            entry.binding = index.convert()
            when (resource) {
                is GpuResource.Uniforms -> {
                    entry.buffer = resource.buffer.wgpu
                    entry.size = resource.bytes.convert()
                }

                is GpuSampler -> entry.sampler = (resource as NativeSampler).wgpu

                is GpuView -> entry.textureView = resource.wgpu
            }
        }
        val descriptor = alloc<WGPUBindGroupDescriptor>()
        descriptor.layout = (layout as NativeLayout).group
        descriptor.entryCount = resources.size.convert()
        descriptor.entries = entries
        NativeBindings(checkNotNull(wgpuDeviceCreateBindGroup(device, descriptor.ptr)))
    }

    override fun shader(label: String, code: String): GpuShader = memScoped {
        val source = alloc<WGPUShaderSourceWGSL>()
        source.chain.sType = WGPUSType_ShaderSourceWGSL
        text(source.code, code)
        val descriptor = alloc<WGPUShaderModuleDescriptor>()
        text(descriptor.label, label)
        descriptor.nextInChain = source.chain.ptr
        val shader = checkNotNull(wgpuDeviceCreateShaderModule(device, descriptor.ptr))
        releases += { wgpuShaderModuleRelease(shader) }
        NativeShader(shader)
    }

    override fun pipeline(spec: GpuPipelineSpec): GpuPipeline = memScoped {
        val descriptor = alloc<WGPURenderPipelineDescriptor>()
        text(descriptor.label, spec.label)
        descriptor.layout = (spec.layout as NativeLayout).pipeline
        descriptor.vertex.module = (spec.shader as NativeShader).wgpu
        text(descriptor.vertex.entryPoint, spec.vertexEntry)
        spec.vertices?.let {
            descriptor.vertex.bufferCount = 1u
            descriptor.vertex.buffers = vertexBuffer(it)
        }
        descriptor.primitive.topology =
            if (spec.lines) WGPUPrimitiveTopology_LineList else WGPUPrimitiveTopology_TriangleList
        descriptor.primitive.frontFace = WGPUFrontFace_CCW
        descriptor.primitive.cullMode = if (spec.hidesBacks) WGPUCullMode_Back else WGPUCullMode_None
        spec.depth?.let { descriptor.depthStencil = depthState(it) }
        descriptor.multisample.count = spec.samples.convert()
        descriptor.multisample.mask = UInt.MAX_VALUE
        val target = alloc<WGPUColorTargetState>()
        spec.colour?.let { target.format = it.wgpu }
        target.writeMask = if (spec.writesColour) WGPUColorWriteMask_All else WGPUColorWriteMask_None
        target.blend = blend(spec.blend)
        val fragment = alloc<WGPUFragmentState>()
        fragment.module = spec.shader.wgpu
        text(fragment.entryPoint, spec.fragmentEntry)
        fragment.targetCount = if (spec.colour == null) 0u else 1u
        fragment.targets = target.ptr
        descriptor.fragment = fragment.ptr
        val pipeline = checkNotNull(wgpuDeviceCreateRenderPipeline(device, descriptor.ptr))
        releases += { wgpuRenderPipelineRelease(pipeline) }
        NativePipeline(pipeline)
    }

    private fun MemScope.vertexBuffer(layout: VertexLayout): CPointer<WGPUVertexBufferLayout> {
        val attributes = allocArray<WGPUVertexAttribute>(layout.attributes.size)
        layout.attributes.forEachIndexed { index, attribute ->
            attributes[index].shaderLocation = attribute.location.convert()
            attributes[index].offset = attribute.offset.convert()
            attributes[index].format = when (attribute.format) {
                VertexFormat.FLOAT -> WGPUVertexFormat_Float32
                VertexFormat.FLOAT2 -> WGPUVertexFormat_Float32x2
                VertexFormat.FLOAT3 -> WGPUVertexFormat_Float32x3
                VertexFormat.FLOAT4 -> WGPUVertexFormat_Float32x4
                VertexFormat.SNORM16_2 -> WGPUVertexFormat_Snorm16x2
                VertexFormat.UNORM8_4 -> WGPUVertexFormat_Unorm8x4
            }
        }
        val buffer = alloc<WGPUVertexBufferLayout>()
        buffer.stepMode = WGPUVertexStepMode_Vertex
        buffer.arrayStride = layout.stride.convert()
        buffer.attributeCount = layout.attributes.size.convert()
        buffer.attributes = attributes
        return buffer.ptr
    }

    private fun MemScope.depthState(depth: GpuDepth): CPointer<WGPUDepthStencilState> {
        val state = alloc<WGPUDepthStencilState>()
        state.format = GpuFormat.DEPTH24.wgpu
        state.depthWriteEnabled = if (depth.writes) WGPUOptionalBool_True else WGPUOptionalBool_False
        state.depthCompare = when (depth.test) {
            GpuDepthTest.NOT_FARTHER -> WGPUCompareFunction_LessEqual
            GpuDepthTest.SAME -> WGPUCompareFunction_Equal
            GpuDepthTest.NONE -> WGPUCompareFunction_Always
        }
        for (face in listOf(state.stencilFront, state.stencilBack)) {
            face.compare = WGPUCompareFunction_Always
            face.failOp = WGPUStencilOperation_Keep
            face.depthFailOp = WGPUStencilOperation_Keep
            face.passOp = WGPUStencilOperation_Keep
        }
        state.depthBias = depth.bias
        state.depthBiasSlopeScale = depth.slopeBias
        return state.ptr
    }

    private fun MemScope.blend(blend: GpuBlend): CPointer<WGPUBlendState>? {
        if (blend == GpuBlend.NONE) return null
        val state = alloc<WGPUBlendState>()
        state.color.operation = WGPUBlendOperation_Add
        state.alpha.operation = WGPUBlendOperation_Add
        state.alpha.srcFactor = WGPUBlendFactor_One
        state.alpha.dstFactor = WGPUBlendFactor_OneMinusSrcAlpha
        when (blend) {
            GpuBlend.BEHIND -> for (part in listOf(state.color, state.alpha)) {
                part.srcFactor = WGPUBlendFactor_OneMinusDstAlpha
                part.dstFactor = WGPUBlendFactor_One
            }

            else -> {
                state.color.srcFactor = WGPUBlendFactor_SrcAlpha
                state.color.dstFactor = WGPUBlendFactor_OneMinusSrcAlpha
            }
        }
        return state.ptr
    }

    override fun encoder(): NativeEncoder = NativeEncoder(checkNotNull(wgpuDeviceCreateCommandEncoder(device, null)), queue)

    override fun pictureBuffer(bytes: Long, onMapped: (Boolean) -> Unit): PictureBuffer =
        NativePictureBuffer(buffer("picture copy", bytes, WGPUBufferUsage_CopyDst or WGPUBufferUsage_MapRead), onMapped)

    override fun poll(wait: Boolean) {
        wgpuDevicePoll(device, if (wait) 1u else 0u, null)
    }

    override fun close() {
        threads.close()
        poll(wait = true)
        releases.forEach { it() }
        wgpuQueueRelease(queue)
        wgpuDeviceRelease(device)
        wgpuAdapterRelease(adapter)
        wgpuInstanceRelease(instance)
        onError.dispose()
    }
}

/** Points [view] to a copy of [value] that lives as long as this scope. */
internal fun MemScope.text(view: WGPUStringView, value: String) {
    val bytes = value.cstr
    view.data = bytes.ptr
    view.length = (bytes.size - 1).convert()
}

internal val GpuFormat.wgpu: WGPUTextureFormat
    get() = when (this) {
        GpuFormat.BGRA8 -> WGPUTextureFormat_BGRA8Unorm
        GpuFormat.BGRA8_SRGB -> WGPUTextureFormat_BGRA8UnormSrgb
        GpuFormat.RGBA8 -> WGPUTextureFormat_RGBA8Unorm
        GpuFormat.RGBA8_SRGB -> WGPUTextureFormat_RGBA8UnormSrgb
        GpuFormat.R8 -> WGPUTextureFormat_R8Unorm
        GpuFormat.RGBA16F -> WGPUTextureFormat_RGBA16Float
        GpuFormat.DEPTH24 -> WGPUTextureFormat_Depth24Plus
    }
