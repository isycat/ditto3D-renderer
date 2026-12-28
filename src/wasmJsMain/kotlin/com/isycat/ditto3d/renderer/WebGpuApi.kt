@file:Suppress("LongParameterList")

package com.isycat.ditto3d.renderer

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine
import kotlin.wasm.unsafe.UnsafeWasmMemoryApi
import kotlin.wasm.unsafe.wasmMemory

/** The parts of the browser's `GPUDevice` that take no descriptor. */
internal external interface JsDevice : JsAny {
    val queue: JsAny

    fun createCommandEncoder(): JsEncoder

    fun destroy()
}

internal external interface JsEncoder : JsAny {
    fun finish(): JsAny
}

internal external interface JsPass : JsAny {
    fun setPipeline(pipeline: JsAny)

    fun setBindGroup(index: Int, group: JsAny)

    fun setVertexBuffer(slot: Int, buffer: JsAny)

    fun setIndexBuffer(buffer: JsAny, format: String)

    fun setScissorRect(x: Int, y: Int, width: Int, height: Int)

    fun draw(vertexCount: Int)

    fun drawIndexed(indexCount: Int, instanceCount: Int, firstIndex: Int)

    fun end()
}

/** A `GPUBuffer` or a `GPUTexture`. */
internal external interface JsMemory : JsAny {
    fun destroy()
}

internal suspend fun promised(promise: JsAny): JsAny? = suspendCoroutine { waiting ->
    settle(promise, { waiting.resume(it) }, { waiting.resumeWithException(IllegalStateException(it)) })
}

private fun settle(promise: JsAny, done: (JsAny?) -> Unit, failed: (String) -> Unit): Unit =
    js("{ promise.then(value => done(value ?? null), error => failed(String(error))); }")

/** A promise of an adapter, or null in a browser without WebGPU. */
internal fun requestAdapter(): JsAny? = js("globalThis.navigator?.gpu?.requestAdapter({ powerPreference: 'high-performance' }) ?? null")

/** Asks for the largest buffers and textures the adapter has: a dense mesh or a large UDIM texture can pass the defaults. */
internal fun requestDevice(adapter: JsAny): JsAny = js(
    """adapter.requestDevice({ requiredLimits: {
            maxBufferSize: adapter.limits.maxBufferSize,
            maxTextureDimension2D: adapter.limits.maxTextureDimension2D,
        } })""",
)

internal fun adapterName(adapter: JsAny): String =
    js("(i => i?.description || [i?.vendor, i?.architecture].filter(Boolean).join(' ') || 'unknown')(adapter.info)")

internal fun drawsOnProcessor(adapter: JsAny): Boolean =
    js("Boolean(adapter.info?.isFallbackAdapter ?? adapter.isFallbackAdapter) || adapter.info?.architecture === 'swiftshader'")

internal fun createBuffer(device: JsAny, label: String, size: Double, use: String): JsMemory =
    js("device.createBuffer({ label, size, usage: GPUBufferUsage[use] | GPUBufferUsage.COPY_DST })")

internal fun writeBuffer(queue: JsAny, buffer: JsAny, offset: Double, data: JsAny, start: Double, size: Double): Unit =
    js("queue.writeBuffer(buffer, offset, data, start, size)")

/** Sends [size] bytes of this module's own memory, which start at [address]. */
@OptIn(UnsafeWasmMemoryApi::class)
internal fun writeBufferFromHere(queue: JsAny, buffer: JsAny, address: Int, size: Int) =
    writeBuffer(queue, buffer, wasmMemory, address, size)

private fun writeBuffer(queue: JsAny, buffer: JsAny, memory: JsAny, address: Int, size: Int): Unit =
    js("queue.writeBuffer(buffer, 0, memory.buffer, address >>> 0, size)")

internal fun createTexture(
    device: JsAny,
    label: String,
    width: Int,
    height: Int,
    format: String,
    mipLevelCount: Int,
    sampleCount: Int,
    target: Boolean,
    sampled: Boolean,
): JsMemory = js(
    """device.createTexture({
            label, size: [width, height], format, mipLevelCount, sampleCount,
            usage: (target ? GPUTextureUsage.RENDER_ATTACHMENT : 0)
                | (sampled ? GPUTextureUsage.TEXTURE_BINDING | GPUTextureUsage.COPY_DST : 0),
        })""",
)

internal fun createView(texture: JsAny, baseMipLevel: Int, mipLevelCount: Int): JsAny =
    js("texture.createView({ baseMipLevel, mipLevelCount })")

/**
 * Sends an area of an image that is [stride] bytes wide. The browser hands every byte between the first and the last to its
 * GPU process, so the rows of a narrow area are put together first.
 */
internal fun writeTexture(queue: JsAny, texture: JsAny, image: JsAny, stride: Int, x: Int, y: Int, width: Int, height: Int): Unit = js(
    """{
            const row = width * 4;
            let data = image, offset = y * stride + x * 4, bytesPerRow = stride;
            if (row < stride && height > 1) {
                data = new Uint8Array(row * height);
                for (let i = 0; i < height; i++) data.set(image.subarray(offset + i * stride, offset + i * stride + row), i * row);
                offset = 0;
                bytesPerRow = row;
            }
            queue.writeTexture({ texture, origin: [x, y] }, data, { offset, bytesPerRow }, [width, height]);
        }""",
)

/** Sends [width] by [height] texels that start at [offset] and have no gaps between their rows. */
internal fun writePackedTexture(queue: JsAny, texture: JsAny, texels: JsAny, offset: Int, x: Int, y: Int, width: Int, height: Int): Unit =
    js("queue.writeTexture({ texture, origin: [x, y] }, texels, { offset, bytesPerRow: width * 4 }, [width, height])")

/** Replaces a whole level of a texture with [size] bytes of this module's own memory, which start at [address]. */
@OptIn(UnsafeWasmMemoryApi::class)
internal fun writeTextureFromHere(queue: JsAny, texture: JsAny, level: Int, address: Int, size: Int, width: Int, height: Int) =
    writeWholeTexture(queue, texture, level, wasmMemory, address, size, width, height)

private fun writeWholeTexture(
    queue: JsAny,
    texture: JsAny,
    level: Int,
    memory: JsAny,
    address: Int,
    size: Int,
    width: Int,
    height: Int,
): Unit = js(
    """{
            const texels = new Uint8Array(memory.buffer, address >>> 0, size);
            queue.writeTexture({ texture, mipLevel: level }, texels, { bytesPerRow: size / height }, [width, height]);
        }""",
)

/** A promise that settles once the GPU has done everything it was given so far. */
internal fun workDone(queue: JsAny): JsAny = js("queue.onSubmittedWorkDone()")

internal fun createSampler(device: JsAny, addressMode: String, maxAnisotropy: Int): JsAny = js(
    """device.createSampler({
            addressModeU: addressMode, addressModeV: addressMode, maxAnisotropy,
            magFilter: 'linear', minFilter: 'linear', mipmapFilter: 'linear',
        })""",
)

internal fun jsList(): JsAny = js("[]")

internal fun add(list: JsAny, item: JsAny): Unit = js("{ list.push(item); }")

internal fun uniformsEntry(binding: Int, minBindingSize: Int): JsAny =
    js("({ binding, visibility: 3, buffer: { type: 'uniform', hasDynamicOffset: true, minBindingSize } })")

internal fun samplerEntry(binding: Int, inVertexStage: Boolean): JsAny =
    js("({ binding, visibility: inVertexStage ? 3 : 2, sampler: { type: 'filtering' } })")

internal fun textureEntry(binding: Int, inVertexStage: Boolean): JsAny =
    js("({ binding, visibility: inVertexStage ? 3 : 2, texture: { sampleType: 'float' } })")

internal fun depthsEntry(binding: Int, multisampled: Boolean): JsAny =
    js("({ binding, visibility: 2, texture: { sampleType: 'depth', multisampled } })")

internal fun createBindGroupLayout(device: JsAny, label: String, entries: JsAny): JsAny =
    js("device.createBindGroupLayout({ label, entries })")

internal fun createPipelineLayout(device: JsAny, label: String, bindGroupLayouts: JsAny): JsAny =
    js("device.createPipelineLayout({ label, bindGroupLayouts })")

/** [resource] is a sampler or a view. */
internal fun boundResource(binding: Int, resource: JsAny): JsAny = js("({ binding, resource })")

internal fun boundUniforms(binding: Int, buffer: JsAny, size: Int): JsAny = js("({ binding, resource: { buffer, offset: 0, size } })")

internal fun createBindGroup(device: JsAny, layout: JsAny, entries: JsAny): JsAny = js("device.createBindGroup({ layout, entries })")

internal fun createShader(device: JsAny, label: String, code: String): JsAny = js("device.createShaderModule({ label, code })")

internal fun vertexAttribute(shaderLocation: Int, offset: Int, format: String): JsAny = js("({ shaderLocation, offset, format })")

internal fun vertexBuffer(arrayStride: Int, attributes: JsAny): JsAny = js("({ arrayStride, attributes })")

internal fun colourTarget(
    format: String,
    colourSource: String,
    colourTarget: String,
    alphaSource: String = "one",
    alphaTarget: String = "one-minus-src-alpha",
): JsAny = blendedTarget(format, colourSource, colourTarget, alphaSource, alphaTarget)

private fun blendedTarget(format: String, colourSource: String, colourTarget: String, alphaSource: String, alphaTarget: String): JsAny = js(
    """({ format, blend: {
            color: { srcFactor: colourSource, dstFactor: colourTarget },
            alpha: { srcFactor: alphaSource, dstFactor: alphaTarget },
        } })""",
)

internal fun colourTarget(format: String, writes: Boolean): JsAny = js("({ format, writeMask: writes ? 15 : 0 })")

internal fun depthState(
    format: String,
    depthWriteEnabled: Boolean,
    depthCompare: String,
    depthBias: Int,
    depthBiasSlopeScale: Float,
): JsAny = js("({ format, depthWriteEnabled, depthCompare, depthBias, depthBiasSlopeScale })")

internal fun createPipeline(
    device: JsAny,
    label: String,
    layout: JsAny,
    module: JsAny,
    vertexEntry: String,
    vertexBuffers: JsAny,
    fragmentEntry: String,
    target: JsAny?,
    topology: String,
    cullMode: String,
    depthStencil: JsAny?,
    samples: Int,
): JsAny = js(
    """device.createRenderPipeline({
            label, layout,
            vertex: { module, entryPoint: vertexEntry, buffers: vertexBuffers },
            fragment: { module, entryPoint: fragmentEntry, targets: target ? [target] : [] },
            primitive: { topology, cullMode },
            depthStencil: depthStencil ?? undefined,
            multisample: { count: samples },
        })""",
)

internal fun beginPass(
    encoder: JsAny,
    label: String,
    view: JsAny?,
    resolve: JsAny?,
    clears: Boolean,
    keeps: Boolean,
    r: Float,
    g: Float,
    b: Float,
    a: Float,
    depth: JsAny?,
    clearsDepth: Boolean,
    keepsDepth: Boolean,
): JsPass = js(
    """encoder.beginRenderPass({
            label,
            colorAttachments: view ? [{
                view, resolveTarget: resolve ?? undefined, clearValue: [r, g, b, a],
                loadOp: clears ? 'clear' : 'load', storeOp: keeps ? 'store' : 'discard',
            }] : [],
            depthStencilAttachment: depth
                ? {
                    view: depth, depthClearValue: 1,
                    depthLoadOp: clearsDepth ? 'clear' : 'load', depthStoreOp: keepsDepth ? 'store' : 'discard',
                }
                : undefined,
        })""",
)

internal fun bindAt(pass: JsAny, index: Int, group: JsAny, offset: Int): Unit = js("pass.setBindGroup(index, group, [offset])")

internal fun submit(queue: JsAny, commands: JsAny): Unit = js("queue.submit([commands])")

internal fun canvasContext(canvas: JsAny): JsAny? = js("canvas.getContext('webgpu')")

internal fun configureCanvas(context: JsAny, device: JsAny, format: String): Unit =
    js("context.configure({ device, format, alphaMode: 'opaque' })")

internal fun unconfigureCanvas(context: JsAny): Unit = js("context.unconfigure()")

internal fun resizeCanvas(canvas: JsAny, width: Int, height: Int): Unit =
    js("{ if (canvas.width !== width) canvas.width = width; if (canvas.height !== height) canvas.height = height; }")

internal fun currentView(context: JsAny): JsAny = js("context.getCurrentTexture().createView()")
