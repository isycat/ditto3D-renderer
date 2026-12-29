package com.isycat.ditto3d.renderer

/**
 * A renderer on the fastest GPU, or null if there is no Vulkan or Metal to draw with.
 *
 * [onError] is told what WebGPU rejects while the renderer is used, on any thread, and when the GPU is lost, as after a
 * driver's restart. Pictures can be wrong or missing from then on: close the renderer, open another and give it everything
 * again.
 */
public expect fun Renderer.Companion.open(onError: (String) -> Unit): Renderer?

/** With [samples] a pixel, or as many as suit the GPU if that is null. */
internal expect fun Renderer.Companion.open(samples: Int?, onError: (String) -> Unit): Renderer?

/** WebGPU through wgpu, which can hand pictures back to the app. */
internal interface DesktopGpu : Gpu {
    /** Runs the callbacks of finished work. With [wait] it first waits for all work handed to the GPU. */
    fun poll(wait: Boolean)

    /** [onMapped] is called by [poll] after each [PictureBuffer.map], with whether it worked. */
    fun pictureBuffer(bytes: Long, onMapped: (Boolean) -> Unit): PictureBuffer
}

/** Memory that the GPU copies a picture into and that the app can then read. */
internal interface PictureBuffer : AutoCloseable {
    /** Copies all of [picture] into it, with rows of [rowBytes]. */
    fun record(encoder: GpuEncoder, picture: GpuTexture, rowBytes: Int)

    /** Asks to read it once the GPU is done with it. */
    fun map()

    /** Copies [height] rows without the gaps between them. Only while it is mapped. */
    fun copyTo(target: PixelTarget, targetRowBytes: Int, rowBytes: Int, height: Int)

    fun unmap()
}
