package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.foreign.ValueLayout.JAVA_LONG
import java.lang.invoke.MethodHandle

/**
 * The functions of wgpu-native that the renderer calls. wgpu's own objects are plain addresses here, and only memory of
 * this side is a [MemorySegment], which stays allocated during the call.
 */
internal object Wgpu {
    private val linker = Linker.nativeLinker()

    /** All callback infos that are passed by value are laid out like this one. */
    private val CALLBACK_INFO = structOf(WGPUBufferMapCallbackInfo_SIZE)
    private val ADAPTER_INFO = structOf(WGPUAdapterInfo_SIZE)
    private val STRING = structOf(WGPUStringView_SIZE)

    /** What WGPUBufferMapCallback, WGPURequestAdapterCallback and WGPUUncapturedErrorCallback are called with. */
    val MAP_CALLBACK: FunctionDescriptor = FunctionDescriptor.ofVoid(JAVA_INT, STRING, JAVA_LONG, JAVA_LONG)
    val REQUEST_CALLBACK: FunctionDescriptor = FunctionDescriptor.ofVoid(JAVA_INT, JAVA_LONG, STRING, JAVA_LONG, JAVA_LONG)
    val ERROR_CALLBACK: FunctionDescriptor = FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, STRING, JAVA_LONG, JAVA_LONG)

    private val ADAPTER_GET_INFO = function("wgpuAdapterGetInfo", JAVA_INT, JAVA_LONG, ADDRESS)
    private val ADAPTER_GET_LIMITS = function("wgpuAdapterGetLimits", JAVA_INT, JAVA_LONG, ADDRESS)
    private val ADAPTER_INFO_FREE_MEMBERS = function("wgpuAdapterInfoFreeMembers", null, ADAPTER_INFO)
    private val ADAPTER_RELEASE = function("wgpuAdapterRelease", null, JAVA_LONG)
    private val ADAPTER_REQUEST_DEVICE = function("wgpuAdapterRequestDevice", JAVA_LONG, JAVA_LONG, ADDRESS, CALLBACK_INFO)
    private val BIND_GROUP_LAYOUT_RELEASE = function("wgpuBindGroupLayoutRelease", null, JAVA_LONG)
    private val BIND_GROUP_RELEASE = function("wgpuBindGroupRelease", null, JAVA_LONG)
    private val BUFFER_DESTROY = function("wgpuBufferDestroy", null, JAVA_LONG)
    private val BUFFER_GET_CONST_MAPPED_RANGE = function("wgpuBufferGetConstMappedRange", JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG)
    private val BUFFER_MAP_ASYNC = function("wgpuBufferMapAsync", JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG, CALLBACK_INFO)
    private val BUFFER_RELEASE = function("wgpuBufferRelease", null, JAVA_LONG)
    private val BUFFER_UNMAP = function("wgpuBufferUnmap", null, JAVA_LONG)
    private val COMMAND_BUFFER_RELEASE = function("wgpuCommandBufferRelease", null, JAVA_LONG)
    private val COMMAND_ENCODER_BEGIN_RENDER_PASS = function("wgpuCommandEncoderBeginRenderPass", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val COMMAND_ENCODER_COPY_TEXTURE_TO_BUFFER =
        function("wgpuCommandEncoderCopyTextureToBuffer", null, JAVA_LONG, ADDRESS, ADDRESS, ADDRESS)
    private val COMMAND_ENCODER_FINISH = function("wgpuCommandEncoderFinish", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val COMMAND_ENCODER_RELEASE = function("wgpuCommandEncoderRelease", null, JAVA_LONG)
    private val CREATE_INSTANCE = function("wgpuCreateInstance", JAVA_LONG, ADDRESS)
    private val DEVICE_CREATE_BIND_GROUP = function("wgpuDeviceCreateBindGroup", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val DEVICE_CREATE_BIND_GROUP_LAYOUT = function("wgpuDeviceCreateBindGroupLayout", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val DEVICE_CREATE_BUFFER = function("wgpuDeviceCreateBuffer", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val DEVICE_CREATE_COMMAND_ENCODER = function("wgpuDeviceCreateCommandEncoder", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val DEVICE_CREATE_PIPELINE_LAYOUT = function("wgpuDeviceCreatePipelineLayout", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val DEVICE_CREATE_RENDER_PIPELINE = function("wgpuDeviceCreateRenderPipeline", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val DEVICE_CREATE_SAMPLER = function("wgpuDeviceCreateSampler", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val DEVICE_CREATE_SHADER_MODULE = function("wgpuDeviceCreateShaderModule", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val DEVICE_CREATE_TEXTURE = function("wgpuDeviceCreateTexture", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val DEVICE_GET_QUEUE = function("wgpuDeviceGetQueue", JAVA_LONG, JAVA_LONG)
    private val DEVICE_POLL = function("wgpuDevicePoll", JAVA_INT, JAVA_LONG, JAVA_INT, ADDRESS)
    private val DEVICE_RELEASE = function("wgpuDeviceRelease", null, JAVA_LONG)
    private val INSTANCE_RELEASE = function("wgpuInstanceRelease", null, JAVA_LONG)
    private val INSTANCE_REQUEST_ADAPTER = function("wgpuInstanceRequestAdapter", JAVA_LONG, JAVA_LONG, ADDRESS, CALLBACK_INFO)
    private val PIPELINE_LAYOUT_RELEASE = function("wgpuPipelineLayoutRelease", null, JAVA_LONG)
    private val QUEUE_RELEASE = function("wgpuQueueRelease", null, JAVA_LONG)
    private val QUEUE_SUBMIT = function("wgpuQueueSubmit", null, JAVA_LONG, JAVA_LONG, ADDRESS)
    private val QUEUE_WRITE_BUFFER = function("wgpuQueueWriteBuffer", null, JAVA_LONG, JAVA_LONG, JAVA_LONG, ADDRESS, JAVA_LONG)
    private val QUEUE_WRITE_TEXTURE = function("wgpuQueueWriteTexture", null, JAVA_LONG, ADDRESS, ADDRESS, JAVA_LONG, ADDRESS, ADDRESS)
    private val RENDER_PASS_ENCODER_DRAW = function("wgpuRenderPassEncoderDraw", null, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT)
    private val RENDER_PASS_ENCODER_DRAW_INDEXED =
        function("wgpuRenderPassEncoderDrawIndexed", null, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT)
    private val RENDER_PASS_ENCODER_END = function("wgpuRenderPassEncoderEnd", null, JAVA_LONG)
    private val RENDER_PASS_ENCODER_RELEASE = function("wgpuRenderPassEncoderRelease", null, JAVA_LONG)
    private val RENDER_PASS_ENCODER_SET_BIND_GROUP =
        function("wgpuRenderPassEncoderSetBindGroup", null, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG, ADDRESS)
    private val RENDER_PASS_ENCODER_SET_INDEX_BUFFER =
        function("wgpuRenderPassEncoderSetIndexBuffer", null, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG)
    private val RENDER_PASS_ENCODER_SET_PIPELINE = function("wgpuRenderPassEncoderSetPipeline", null, JAVA_LONG, JAVA_LONG)
    private val RENDER_PASS_ENCODER_SET_SCISSOR_RECT =
        function("wgpuRenderPassEncoderSetScissorRect", null, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT)
    private val RENDER_PASS_ENCODER_SET_VERTEX_BUFFER =
        function("wgpuRenderPassEncoderSetVertexBuffer", null, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG)
    private val RENDER_PIPELINE_RELEASE = function("wgpuRenderPipelineRelease", null, JAVA_LONG)
    private val SAMPLER_RELEASE = function("wgpuSamplerRelease", null, JAVA_LONG)
    private val SHADER_MODULE_RELEASE = function("wgpuShaderModuleRelease", null, JAVA_LONG)
    private val TEXTURE_CREATE_VIEW = function("wgpuTextureCreateView", JAVA_LONG, JAVA_LONG, ADDRESS)
    private val TEXTURE_DESTROY = function("wgpuTextureDestroy", null, JAVA_LONG)
    private val TEXTURE_RELEASE = function("wgpuTextureRelease", null, JAVA_LONG)
    private val TEXTURE_VIEW_RELEASE = function("wgpuTextureViewRelease", null, JAVA_LONG)

    fun adapterGetInfo(adapter: Long, info: MemorySegment): Int = ADAPTER_GET_INFO.invokeExact(adapter, info) as Int

    fun adapterGetLimits(adapter: Long, limits: MemorySegment): Int = ADAPTER_GET_LIMITS.invokeExact(adapter, limits) as Int

    fun adapterInfoFreeMembers(adapterInfo: MemorySegment) {
        ADAPTER_INFO_FREE_MEMBERS.invokeExact(adapterInfo)
    }

    fun adapterRelease(adapter: Long) {
        ADAPTER_RELEASE.invokeExact(adapter)
    }

    fun adapterRequestDevice(adapter: Long, descriptor: MemorySegment, callbackInfo: MemorySegment): Long =
        ADAPTER_REQUEST_DEVICE.invokeExact(adapter, descriptor, callbackInfo) as Long

    fun bindGroupLayoutRelease(bindGroupLayout: Long) {
        BIND_GROUP_LAYOUT_RELEASE.invokeExact(bindGroupLayout)
    }

    fun bindGroupRelease(bindGroup: Long) {
        BIND_GROUP_RELEASE.invokeExact(bindGroup)
    }

    fun bufferDestroy(buffer: Long) {
        BUFFER_DESTROY.invokeExact(buffer)
    }

    fun bufferGetConstMappedRange(buffer: Long, offset: Long, size: Long): Long =
        BUFFER_GET_CONST_MAPPED_RANGE.invokeExact(buffer, offset, size) as Long

    fun bufferMapAsync(buffer: Long, mode: Long, offset: Long, size: Long, callbackInfo: MemorySegment): Long =
        BUFFER_MAP_ASYNC.invokeExact(buffer, mode, offset, size, callbackInfo) as Long

    fun bufferRelease(buffer: Long) {
        BUFFER_RELEASE.invokeExact(buffer)
    }

    fun bufferUnmap(buffer: Long) {
        BUFFER_UNMAP.invokeExact(buffer)
    }

    fun commandBufferRelease(commandBuffer: Long) {
        COMMAND_BUFFER_RELEASE.invokeExact(commandBuffer)
    }

    fun commandEncoderBeginRenderPass(commandEncoder: Long, descriptor: MemorySegment): Long =
        COMMAND_ENCODER_BEGIN_RENDER_PASS.invokeExact(commandEncoder, descriptor) as Long

    fun commandEncoderCopyTextureToBuffer(
        commandEncoder: Long,
        source: MemorySegment,
        destination: MemorySegment,
        copySize: MemorySegment,
    ) {
        COMMAND_ENCODER_COPY_TEXTURE_TO_BUFFER.invokeExact(commandEncoder, source, destination, copySize)
    }

    fun commandEncoderFinish(commandEncoder: Long, descriptor: MemorySegment): Long =
        COMMAND_ENCODER_FINISH.invokeExact(commandEncoder, descriptor) as Long

    fun commandEncoderRelease(commandEncoder: Long) {
        COMMAND_ENCODER_RELEASE.invokeExact(commandEncoder)
    }

    fun createInstance(descriptor: MemorySegment): Long = CREATE_INSTANCE.invokeExact(descriptor) as Long

    fun deviceCreateBindGroup(device: Long, descriptor: MemorySegment): Long =
        DEVICE_CREATE_BIND_GROUP.invokeExact(device, descriptor) as Long

    fun deviceCreateBindGroupLayout(device: Long, descriptor: MemorySegment): Long =
        DEVICE_CREATE_BIND_GROUP_LAYOUT.invokeExact(device, descriptor) as Long

    fun deviceCreateBuffer(device: Long, descriptor: MemorySegment): Long = DEVICE_CREATE_BUFFER.invokeExact(device, descriptor) as Long

    fun deviceCreateCommandEncoder(device: Long, descriptor: MemorySegment): Long =
        DEVICE_CREATE_COMMAND_ENCODER.invokeExact(device, descriptor) as Long

    fun deviceCreatePipelineLayout(device: Long, descriptor: MemorySegment): Long =
        DEVICE_CREATE_PIPELINE_LAYOUT.invokeExact(device, descriptor) as Long

    fun deviceCreateRenderPipeline(device: Long, descriptor: MemorySegment): Long =
        DEVICE_CREATE_RENDER_PIPELINE.invokeExact(device, descriptor) as Long

    fun deviceCreateSampler(device: Long, descriptor: MemorySegment): Long = DEVICE_CREATE_SAMPLER.invokeExact(device, descriptor) as Long

    fun deviceCreateShaderModule(device: Long, descriptor: MemorySegment): Long =
        DEVICE_CREATE_SHADER_MODULE.invokeExact(device, descriptor) as Long

    fun deviceCreateTexture(device: Long, descriptor: MemorySegment): Long = DEVICE_CREATE_TEXTURE.invokeExact(device, descriptor) as Long

    fun deviceGetQueue(device: Long): Long = DEVICE_GET_QUEUE.invokeExact(device) as Long

    fun devicePoll(device: Long, wait: Int, submissionIndex: MemorySegment): Int =
        DEVICE_POLL.invokeExact(device, wait, submissionIndex) as Int

    fun deviceRelease(device: Long) {
        DEVICE_RELEASE.invokeExact(device)
    }

    fun instanceRelease(instance: Long) {
        INSTANCE_RELEASE.invokeExact(instance)
    }

    fun instanceRequestAdapter(instance: Long, options: MemorySegment, callbackInfo: MemorySegment): Long =
        INSTANCE_REQUEST_ADAPTER.invokeExact(instance, options, callbackInfo) as Long

    fun pipelineLayoutRelease(pipelineLayout: Long) {
        PIPELINE_LAYOUT_RELEASE.invokeExact(pipelineLayout)
    }

    fun queueRelease(queue: Long) {
        QUEUE_RELEASE.invokeExact(queue)
    }

    fun queueSubmit(queue: Long, commandCount: Long, commands: MemorySegment) {
        QUEUE_SUBMIT.invokeExact(queue, commandCount, commands)
    }

    fun queueWriteBuffer(queue: Long, buffer: Long, bufferOffset: Long, data: MemorySegment, size: Long) {
        QUEUE_WRITE_BUFFER.invokeExact(queue, buffer, bufferOffset, data, size)
    }

    fun queueWriteTexture(
        queue: Long,
        destination: MemorySegment,
        data: MemorySegment,
        dataSize: Long,
        dataLayout: MemorySegment,
        writeSize: MemorySegment,
    ) {
        QUEUE_WRITE_TEXTURE.invokeExact(queue, destination, data, dataSize, dataLayout, writeSize)
    }

    fun renderPassEncoderDraw(renderPassEncoder: Long, vertexCount: Int, instanceCount: Int, firstVertex: Int, firstInstance: Int) {
        RENDER_PASS_ENCODER_DRAW.invokeExact(renderPassEncoder, vertexCount, instanceCount, firstVertex, firstInstance)
    }

    fun renderPassEncoderDrawIndexed(
        renderPassEncoder: Long,
        indexCount: Int,
        instanceCount: Int,
        firstIndex: Int,
        baseVertex: Int,
        firstInstance: Int,
    ) {
        RENDER_PASS_ENCODER_DRAW_INDEXED.invokeExact(renderPassEncoder, indexCount, instanceCount, firstIndex, baseVertex, firstInstance)
    }

    fun renderPassEncoderEnd(renderPassEncoder: Long) {
        RENDER_PASS_ENCODER_END.invokeExact(renderPassEncoder)
    }

    fun renderPassEncoderRelease(renderPassEncoder: Long) {
        RENDER_PASS_ENCODER_RELEASE.invokeExact(renderPassEncoder)
    }

    fun renderPassEncoderSetBindGroup(
        renderPassEncoder: Long,
        groupIndex: Int,
        group: Long,
        dynamicOffsetCount: Long,
        dynamicOffsets: MemorySegment,
    ) {
        RENDER_PASS_ENCODER_SET_BIND_GROUP.invokeExact(renderPassEncoder, groupIndex, group, dynamicOffsetCount, dynamicOffsets)
    }

    fun renderPassEncoderSetIndexBuffer(renderPassEncoder: Long, buffer: Long, format: Int, offset: Long, size: Long) {
        RENDER_PASS_ENCODER_SET_INDEX_BUFFER.invokeExact(renderPassEncoder, buffer, format, offset, size)
    }

    fun renderPassEncoderSetPipeline(renderPassEncoder: Long, pipeline: Long) {
        RENDER_PASS_ENCODER_SET_PIPELINE.invokeExact(renderPassEncoder, pipeline)
    }

    fun renderPassEncoderSetScissorRect(renderPassEncoder: Long, x: Int, y: Int, width: Int, height: Int) {
        RENDER_PASS_ENCODER_SET_SCISSOR_RECT.invokeExact(renderPassEncoder, x, y, width, height)
    }

    fun renderPassEncoderSetVertexBuffer(renderPassEncoder: Long, slot: Int, buffer: Long, offset: Long, size: Long) {
        RENDER_PASS_ENCODER_SET_VERTEX_BUFFER.invokeExact(renderPassEncoder, slot, buffer, offset, size)
    }

    fun renderPipelineRelease(renderPipeline: Long) {
        RENDER_PIPELINE_RELEASE.invokeExact(renderPipeline)
    }

    fun samplerRelease(sampler: Long) {
        SAMPLER_RELEASE.invokeExact(sampler)
    }

    fun shaderModuleRelease(shaderModule: Long) {
        SHADER_MODULE_RELEASE.invokeExact(shaderModule)
    }

    fun textureCreateView(texture: Long, descriptor: MemorySegment): Long = TEXTURE_CREATE_VIEW.invokeExact(texture, descriptor) as Long

    fun textureDestroy(texture: Long) {
        TEXTURE_DESTROY.invokeExact(texture)
    }

    fun textureRelease(texture: Long) {
        TEXTURE_RELEASE.invokeExact(texture)
    }

    fun textureViewRelease(textureView: Long) {
        TEXTURE_VIEW_RELEASE.invokeExact(textureView)
    }

    /** Lets wgpu call [handle] for as long as [arena] is open. */
    fun callback(handle: MethodHandle, type: FunctionDescriptor, arena: Arena): MemorySegment = linker.upcallStub(handle, type, arena)

    @Suppress("SpreadOperator") // Once for each function.
    private fun function(name: String, result: MemoryLayout?, vararg arguments: MemoryLayout): MethodHandle = linker.downcallHandle(
        WgpuLibrary.symbols.find(name).orElseThrow(),
        if (result == null) FunctionDescriptor.ofVoid(*arguments) else FunctionDescriptor.of(result, *arguments),
    )

    /** A struct of integers and pointers, whose fields calls do not tell apart. */
    @Suppress("SpreadOperator")
    private fun structOf(bytes: Long): MemoryLayout = MemoryLayout.structLayout(*Array((bytes / Long.SIZE_BYTES).toInt()) { JAVA_LONG })
}
