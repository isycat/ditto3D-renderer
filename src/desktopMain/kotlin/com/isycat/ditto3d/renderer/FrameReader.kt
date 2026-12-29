package com.isycat.ditto3d.renderer

import kotlin.time.Duration
import kotlin.time.measureTime

/**
 * Draws pictures and copies them into the app's memory, as rows from the top of blue, green, red and alpha bytes
 * without gaps between them.
 *
 * [close] it before the [renderer].
 */
public class FrameReader(private val renderer: Renderer) : AutoCloseable {
    private val gpu = renderer.gpu as DesktopGpu
    private var picture: GpuTexture? = null
    private var copies: List<PictureCopy> = emptyList()

    /** The number of the frame that drawing last started for, from 1 on. */
    public var started: Long = 0
        private set

    /**
     * The number of the frame that was last copied into a target, or 0 before the first. While frames are pipelined, it is
     * behind [started]. An app that draws over the picture needs it to know which camera that picture was drawn with.
     */
    public var delivered: Long = 0
        private set

    /** How often drawing had to wait because the GPU was two frames behind. */
    public var waits: Long = 0
        private set

    /** How long the CPU took to copy the last delivered picture into its target. Leaves out the GPU's own copy before that. */
    public var copyTime: Duration = Duration.ZERO
        private set

    /** Draws a frame and waits until it is in [target]. */
    public fun render(frame: Frame, draws: List<MeshDraw>, overlays: Overlays, target: PixelTarget) {
        prepare(frame, target)
        copies.forEach { it.discard(gpu) }
        val copy = copies[0]
        submit(frame, draws, overlays, copy)
        copy.await(gpu)
        copy.deliverTo(target)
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
            if (delivered) it.discard(gpu) else it.deliverTo(target)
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
        newest.deliverTo(target)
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
        renderer.draw(frame, draws, overlays, picture.view) { copy.record(it, picture) }
        copy.start(++started)
    }

    private fun moveNewest(target: PixelTarget): Boolean {
        val newest = copies.filter { it.isReady }.maxByOrNull { it.frame } ?: return false
        newest.deliverTo(target)
        copies.forEach { if (it.isReady) it.discard(gpu) }
        return true
    }

    private fun PictureCopy.deliverTo(target: PixelTarget) {
        copyTime = measureTime { moveTo(target) }
        delivered = frame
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
public expect class PixelTarget {
    internal val bytes: Long
}

/** A picture on its way from the GPU. */
private class PictureCopy(gpu: DesktopGpu, private val width: Int, private val height: Int) {
    private enum class State { IDLE, PENDING, READY, FAILED }

    private val rowBytes = (width * 4 + ROW_ALIGNMENT - 1) / ROW_ALIGNMENT * ROW_ALIGNMENT
    private val buffer = gpu.pictureBuffer(rowBytes.toLong() * height) { state = if (it) State.READY else State.FAILED }
    private var state = State.IDLE

    /** Which frame it holds. Later frames have higher numbers. */
    var frame = 0L
        private set

    val isIdle: Boolean get() = state == State.IDLE
    val isReady: Boolean get() = state == State.READY

    fun record(encoder: GpuEncoder, picture: GpuTexture): Unit = buffer.record(encoder, picture, rowBytes)

    fun start(frame: Long) {
        this.frame = frame
        state = State.PENDING
        buffer.map()
    }

    fun await(gpu: DesktopGpu) {
        if (state == State.PENDING) gpu.poll(wait = true)
        if (state == State.READY) return
        state = State.IDLE
        error("The GPU did not hand over the picture")
    }

    fun moveTo(target: PixelTarget) {
        buffer.copyTo(target, width * 4, rowBytes, height)
        release()
    }

    fun discard(gpu: DesktopGpu) {
        if (state == State.PENDING) gpu.poll(wait = true)
        if (state == State.READY) release()
        state = State.IDLE
    }

    private fun release() {
        buffer.unmap()
        state = State.IDLE
    }

    fun close(gpu: DesktopGpu) {
        discard(gpu)
        buffer.close()
    }

    private companion object {
        /** WebGPU copies rows to multiples of this. */
        const val ROW_ALIGNMENT = 256
    }
}
