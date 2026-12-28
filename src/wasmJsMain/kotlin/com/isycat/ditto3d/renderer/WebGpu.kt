package com.isycat.ditto3d.renderer

import kotlin.wasm.unsafe.Pointer
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.withScopedMemoryAllocator

/** The browser's WebGPU with at most [mostSamples] a pixel, or null where there is none. Works in a page and in a worker. */
internal suspend fun webGpu(mostSamples: Int = 4): WebGpu? {
    val adapter = requestAdapter()?.let { promised(it) } ?: return null
    return WebGpu(
        device = checkNotNull(promised(requestDevice(adapter))).unsafeCast<JsDevice>(),
        name = "WebGPU (${adapterName(adapter)})",
        samples = if (drawsOnProcessor(adapter)) 1 else mostSamples,
    )
}

internal class WebGpu(val device: JsDevice, override val name: String, override val samples: Int) : Gpu {
    private val queue = device.queue

    override fun buffer(label: String, bytes: Long, use: GpuBufferUse): GpuBuffer {
        val usage = when (use) {
            GpuBufferUse.VERTICES -> "VERTEX"
            GpuBufferUse.INDICES -> "INDEX"
            GpuBufferUse.UNIFORMS -> "UNIFORM"
        }
        return WebBuffer(createBuffer(device, label, bytes.toDouble(), usage), bytes)
    }

    override fun write(buffer: GpuBuffer, offset: Long, data: MemoryView, start: Long, bytes: Long) {
        writeBuffer(queue, buffer.js, offset.toDouble(), data.array, start.toDouble(), bytes.toDouble())
    }

    override fun write(buffer: GpuBuffer, data: IntArray, count: Int): Unit =
        withInts(count, { data[it] }) { writeBufferFromHere(queue, buffer.js, it, count * Int.SIZE_BYTES) }

    override fun write(buffer: GpuBuffer, data: FloatArray): Unit =
        withInts(data.size, { data[it].toRawBits() }) { writeBufferFromHere(queue, buffer.js, it, data.size * Int.SIZE_BYTES) }

    /** Kotlin's arrays are out of the browser's reach, so they go through linear memory: one call instead of one per number. */
    @OptIn(UnsafeWasmMemoryApi::class)
    private inline fun withInts(count: Int, value: (Int) -> Int, send: (address: Int) -> Unit) {
        if (count == 0) return
        withScopedMemoryAllocator { memory ->
            val start = memory.allocate(count * Int.SIZE_BYTES)
            for (i in 0 until count) Pointer(start.address + (i * Int.SIZE_BYTES).toUInt()).storeInt(value(i))
            send(start.address.toInt())
        }
    }

    override fun texture(spec: GpuTextureSpec): GpuTexture = WebTexture(
        createTexture(
            device,
            spec.label,
            spec.width,
            spec.height,
            spec.format.js,
            spec.levels,
            spec.samples,
            spec.target,
            spec.sampled,
        ),
        spec,
    )

    override fun write(texture: GpuTexture, area: Area, image: MemoryView) {
        val stride = texture.spec.width * 4
        writeTexture(queue, (texture as WebTexture).js, image.array, stride, area.x, area.y, area.width, area.height)
    }

    override fun write(texture: GpuTexture, level: Int, texels: IntArray) {
        val area = texture.spec.whole(level)
        withInts(texels.size, { texels[it] }) {
            writeTextureFromHere(queue, (texture as WebTexture).js, level, it, texels.size * Int.SIZE_BYTES, area.width, area.height)
        }
    }

    /** Sends areas whose texels follow one another in [texels] without gaps. */
    fun writePacked(texture: GpuTexture, areas: List<Area>, texels: MemoryView) {
        var start = 0
        for (area in areas) {
            writePackedTexture(queue, (texture as WebTexture).js, texels.array, start, area.x, area.y, area.width, area.height)
            start += area.width * area.height * 4
        }
    }

    /** WebAssembly has one thread and no way to read the image in place, so the GPU draws them. */
    override fun levels(texture: GpuTexture): GpuLevels? = null

    override fun sampler(repeats: Boolean, anisotropy: Int): GpuSampler =
        WebSampler(createSampler(device, if (repeats) "repeat" else "clamp-to-edge", anisotropy))

    override fun layout(label: String, vararg slots: GpuSlot, after: GpuLayout?): GpuLayout {
        val entries = jsList()
        slots.forEachIndexed { binding, slot ->
            val entry = when (slot) {
                is GpuSlot.Uniforms -> uniformsEntry(binding, slot.bytes)
                is GpuSlot.Sampler -> samplerEntry(binding, slot.inVertexStage)
                is GpuSlot.Texture -> textureEntry(binding, slot.inVertexStage)
                GpuSlot.Depths -> depthsEntry(binding, multisampled = samples > 1)
            }
            add(entries, entry)
        }
        val groups = createBindGroupLayout(device, label, entries)
        val all = jsList()
        (after as WebLayout?)?.let { add(all, it.js) }
        add(all, groups)
        return WebLayout(groups, createPipelineLayout(device, label, all))
    }

    override fun bindings(layout: GpuLayout, vararg resources: GpuResource): GpuBindings {
        val entries = jsList()
        resources.forEachIndexed { binding, resource ->
            val entry = when (resource) {
                is GpuResource.Uniforms -> boundUniforms(binding, resource.buffer.js, resource.bytes)
                is GpuSampler -> boundResource(binding, (resource as WebSampler).js)
                is GpuView -> boundResource(binding, resource.js)
            }
            add(entries, entry)
        }
        return WebBindings(createBindGroup(device, (layout as WebLayout).js, entries))
    }

    override fun shader(label: String, code: String): GpuShader = WebShader(createShader(device, label, code))

    override fun pipeline(spec: GpuPipelineSpec): GpuPipeline = WebPipeline(
        createPipeline(
            device = device,
            label = spec.label,
            layout = (spec.layout as WebLayout).pipeline,
            module = (spec.shader as WebShader).js,
            vertexEntry = spec.vertexEntry,
            vertexBuffers = jsList().also { list -> spec.vertices?.let { add(list, it.toJs()) } },
            fragmentEntry = spec.fragmentEntry,
            target = spec.colour?.let {
                when (spec.blend) {
                    GpuBlend.NONE -> colourTarget(it.js, spec.writesColour)
                    GpuBlend.ALPHA -> colourTarget(it.js, "src-alpha", "one-minus-src-alpha")
                    GpuBlend.SCREEN -> colourTarget(it.js, "one", "one-minus-src")
                    GpuBlend.BEHIND -> colourTarget(it.js, "one-minus-dst-alpha", "one", "one-minus-dst-alpha", "one")
                }
            },
            topology = if (spec.lines) "line-list" else "triangle-list",
            cullMode = if (spec.hidesBacks) "back" else "none",
            depthStencil = spec.depth?.let {
                val compare = when (it.test) {
                    GpuDepthTest.NOT_FARTHER -> "less-equal"
                    GpuDepthTest.SAME -> "equal"
                    GpuDepthTest.NONE -> "always"
                }
                depthState(GpuFormat.DEPTH24.js, it.writes, compare, it.bias, it.slopeBias)
            },
            samples = spec.samples,
        ),
    )

    override fun encoder(): GpuEncoder = WebEncoder(queue, device.createCommandEncoder())

    override fun close(): Unit = device.destroy()
}

private fun VertexLayout.toJs(): JsAny {
    val list = jsList()
    for (attribute in attributes) {
        val format = when (attribute.format) {
            VertexFormat.FLOAT -> "float32"
            VertexFormat.FLOAT2 -> "float32x2"
            VertexFormat.FLOAT3 -> "float32x3"
            VertexFormat.FLOAT4 -> "float32x4"
            VertexFormat.SNORM16_2 -> "snorm16x2"
            VertexFormat.UNORM8_4 -> "unorm8x4"
        }
        add(list, vertexAttribute(attribute.location, attribute.offset, format))
    }
    return vertexBuffer(stride, list)
}

internal val GpuFormat.js: String
    get() = when (this) {
        GpuFormat.BGRA8 -> "bgra8unorm"
        GpuFormat.BGRA8_SRGB -> "bgra8unorm-srgb"
        GpuFormat.RGBA8 -> "rgba8unorm"
        GpuFormat.RGBA8_SRGB -> "rgba8unorm-srgb"
        GpuFormat.R8 -> "r8unorm"
        GpuFormat.RGBA16F -> "rgba16float"
        GpuFormat.DEPTH24 -> "depth24plus"
    }

private val GpuBuffer.js: JsAny get() = (this as WebBuffer).js

internal val GpuView.js: JsAny get() = (this as WebView).js

private class WebBuffer(val js: JsMemory, override val bytes: Long) : GpuBuffer {
    override fun close(): Unit = js.destroy()
}

internal class WebView(val js: JsAny) : GpuView

private class WebTexture(val js: JsMemory, override val spec: GpuTextureSpec) : GpuTexture {
    override val view: GpuView = WebView(createView(js, 0, spec.levels))
    private val levels = arrayOfNulls<GpuView>(spec.levels)

    override fun level(level: Int): GpuView = levels[level] ?: WebView(createView(js, level, 1)).also { levels[level] = it }

    override fun close(): Unit = js.destroy()
}

private class WebSampler(val js: JsAny) : GpuSampler

private class WebLayout(val js: JsAny, val pipeline: JsAny) : GpuLayout

private class WebShader(val js: JsAny) : GpuShader

private class WebPipeline(val js: JsAny) : GpuPipeline

private class WebBindings(val js: JsAny) : GpuBindings {
    /** The browser frees them with the last reference. */
    override fun close(): Unit = Unit
}

private class WebEncoder(private val queue: JsAny, private val js: JsEncoder) : GpuEncoder {
    override fun pass(spec: GpuPassSpec): GpuPass {
        val clear = spec.clear
        return WebPass(
            beginPass(
                encoder = js,
                label = spec.label,
                view = spec.colour?.js,
                resolve = spec.resolve?.js,
                clears = clear != null,
                keeps = spec.resolve == null || spec.keepsColour,
                r = clear?.get(0) ?: 0f,
                g = clear?.get(1) ?: 0f,
                b = clear?.get(2) ?: 0f,
                a = clear?.get(3) ?: 0f,
                depth = spec.depth?.js,
                clearsDepth = spec.clearsDepth,
                keepsDepth = spec.keepsDepth,
            ),
        )
    }

    override fun submit(): Unit = submit(queue, js.finish())
}

private class WebPass(private val js: JsPass) : GpuPass {
    override fun pipeline(pipeline: GpuPipeline): Unit = js.setPipeline((pipeline as WebPipeline).js)

    override fun bindings(bindings: GpuBindings, offset: Int, group: Int) {
        val bound = (bindings as WebBindings).js
        if (offset == GpuPass.NO_UNIFORMS) js.setBindGroup(group, bound) else bindAt(js, group, bound, offset)
    }

    override fun vertices(buffer: GpuBuffer): Unit = js.setVertexBuffer(0, buffer.js)

    override fun indices(buffer: GpuBuffer): Unit = js.setIndexBuffer(buffer.js, "uint32")

    override fun scissor(area: Area): Unit = js.setScissorRect(area.x, area.y, area.width, area.height)

    override fun draw(vertexCount: Int): Unit = js.draw(vertexCount)

    override fun drawIndexed(indexCount: Int, firstIndex: Int): Unit = js.drawIndexed(indexCount, 1, firstIndex)

    override fun end(): Unit = js.end()
}
