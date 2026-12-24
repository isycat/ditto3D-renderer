package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.StableRef
import kotlinx.cinterop.alloc
import kotlinx.cinterop.asStableRef
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.plus
import kotlinx.cinterop.readValue
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.staticCFunction
import platform.posix.memcpy

/**
 * Draws pictures and copies them into the app's memory, as rows from the top of blue, green, red and alpha bytes
 * without gaps between them.
 *
 * [close] it before the [renderer].
 */
public class FrameReader(private val renderer: Renderer) : AutoCloseable {
    private val gpu = renderer.gpu as NativeGpu
    private var picture: GpuTexture? = null
    private var copies: List<PictureCopy> = emptyList()
    private var frames = 0L

    /** How often drawing had to wait because the GPU was two frames behind. */
    public var waits: Long = 0
        private set

    /** Draws a frame and waits until it is in [target]. */
    public fun render(frame: Frame, draws: List<MeshDraw>, overlays: Overlays, target: PixelTarget) {
        prepare(frame, target)
        copies.forEach { it.discard(gpu) }
        val copy = copies[0]
        submit(frame, draws, overlays, copy)
        copy.await(gpu)
        copy.moveTo(target)
    }

    /**
     * Starts drawing a frame, and copies the newest finished one into [target] without waiting for the GPU. It only waits
     * if both earlier frames are still being drawn. False if no frame was finished, and [target] was left as it is.
     */
    public fun renderPipelined(frame: Frame, draws: List<MeshDraw>, overlays: Overlays, target: PixelTarget): Boolean {
        prepare(frame, target)
        gpu.poll(wait = false)
        var delivered = moveNewest(target)
        val free = copies.firstOrNull { it.isIdle } ?: copies.minBy { it.frame }.also {
            waits++
            it.await(gpu)
            if (delivered) it.discard(gpu) else it.moveTo(target)
            delivered = true
        }
        submit(frame, draws, overlays, free)
        return delivered
    }

    /**
     * Copies a frame that [renderPipelined] started and that finished since into [target], without waiting or drawing.
     * False while there is none.
     */
    public fun takeReady(target: PixelTarget): Boolean {
        if (copies.all { it.isIdle }) return false
        gpu.poll(wait = false)
        return moveNewest(target)
    }

    /** Waits for the last frame [renderPipelined] started and copies it into [target]. False if it was already taken. */
    public fun flush(target: PixelTarget): Boolean {
        val newest = copies.filterNot { it.isIdle }.maxByOrNull { it.frame } ?: return false
        newest.await(gpu)
        newest.moveTo(target)
        copies.forEach { it.discard(gpu) }
        return true
    }

    private fun prepare(frame: Frame, target: PixelTarget) {
        val width = frame.width.coerceAtLeast(1)
        val height = frame.height.coerceAtLeast(1)
        require(target.bytes >= width.toLong() * height * 4) { "The target is too small for $width x $height" }
        val spec = picture?.spec
        if (spec?.width == width && spec.height == height) return
        closePicture()
        picture = gpu.texture(GpuTextureSpec("picture", width, height, GpuFormat.BGRA8, target = true, sampled = false))
        copies = List(COPIES) { PictureCopy(gpu, width, height) }
    }

    private fun submit(frame: Frame, draws: List<MeshDraw>, overlays: Overlays, copy: PictureCopy) {
        val picture = checkNotNull(picture)
        renderer.draw(frame, draws, overlays, picture.view) { copy.record(it as NativeEncoder, picture) }
        copy.start(++frames)
    }

    private fun moveNewest(target: PixelTarget): Boolean {
        val newest = copies.filter { it.isReady }.maxByOrNull { it.frame } ?: return false
        newest.moveTo(target)
        copies.forEach { if (it.isReady) it.discard(gpu) }
        return true
    }

    private fun closePicture() {
        copies.forEach { it.close(gpu) }
        copies = emptyList()
        picture?.close()
        picture = null
    }

    override fun close(): Unit = closePicture()

    private companion object {
        const val COPIES = 2
    }
}

/** Where a picture is copied to, such as the pixels of a bitmap. */
public class PixelTarget(internal val pointer: COpaquePointer, internal val bytes: Long)

/** A picture on its way from the GPU. */
private class PictureCopy(gpu: NativeGpu, private val width: Int, private val height: Int) {
    private enum class State { IDLE, PENDING, READY, FAILED }

    private val rowBytes = (width * 4 + ROW_ALIGNMENT - 1) / ROW_ALIGNMENT * ROW_ALIGNMENT
    private val bytes = rowBytes.toLong() * height
    private val buffer = gpu.buffer("picture copy", bytes, WGPUBufferUsage_CopyDst or WGPUBufferUsage_MapRead)
    private val self = StableRef.create(this)
    private var state = State.IDLE

    /** Which frame it holds. Later frames have higher numbers. */
    var frame = 0L
        private set

    val isIdle: Boolean get() = state == State.IDLE
    val isReady: Boolean get() = state == State.READY

    fun record(encoder: NativeEncoder, picture: GpuTexture): Unit = encoder.copy(picture, buffer, rowBytes)

    fun start(frame: Long): Unit = memScoped {
        this@PictureCopy.frame = frame
        state = State.PENDING
        val callback = alloc<WGPUBufferMapCallbackInfo>()
        callback.mode = WGPUCallbackMode_AllowProcessEvents
        callback.userdata1 = self.asCPointer()
        callback.callback = staticCFunction { status, _, userData, _ ->
            userData!!.asStableRef<PictureCopy>().get().state =
                if (status == WGPUMapAsyncStatus_Success) State.READY else State.FAILED
        }
        wgpuBufferMapAsync(buffer.wgpu, WGPUMapMode_Read, 0u, bytes.convert(), callback.readValue())
    }

    fun await(gpu: NativeGpu) {
        if (state == State.PENDING) gpu.poll(wait = true)
        if (state == State.READY) return
        state = State.IDLE
        error("The GPU did not hand over the picture")
    }

    fun moveTo(target: PixelTarget) {
        val from = checkNotNull(wgpuBufferGetConstMappedRange(buffer.wgpu, 0u, bytes.convert())).reinterpret<ByteVar>()
        val row = width.toLong() * 4
        if (row == rowBytes.toLong()) {
            memcpy(target.pointer, from, bytes.convert())
        } else {
            val to = target.pointer.reinterpret<ByteVar>()
            for (y in 0L until height) memcpy(to + y * row, from + y * rowBytes, row.convert())
        }
        release()
    }

    fun discard(gpu: NativeGpu) {
        if (state == State.PENDING) gpu.poll(wait = true)
        if (state == State.READY) release()
        state = State.IDLE
    }

    private fun release() {
        wgpuBufferUnmap(buffer.wgpu)
        state = State.IDLE
    }

    fun close(gpu: NativeGpu) {
        discard(gpu)
        buffer.close()
        self.dispose()
    }

    private companion object {
        /** WebGPU copies rows to multiples of this. */
        const val ROW_ALIGNMENT = 256
    }
}
