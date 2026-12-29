package com.isycat.ditto3d.renderer

/**
 * What the renderer needs from a platform's WebGPU.
 *
 * Samplers, layouts, shaders and pipelines last until it is closed. Everything else has to be closed before it.
 */
internal interface Gpu : AutoCloseable {
    /** The graphics API and the device, such as "Vulkan (GeForce RTX 4090)". */
    val name: String

    /** Samples per pixel of the main pass: 4, or 1 where the processor does the drawing. */
    val samples: Int

    fun buffer(label: String, bytes: Long, use: GpuBufferUse): GpuBuffer

    /** Copies [bytes] bytes of [data] into [buffer]. Offsets and size are multiples of 4. */
    fun write(buffer: GpuBuffer, offset: Long, data: MemoryView, start: Long, bytes: Long)

    fun write(buffer: GpuBuffer, data: IntArray, count: Int)

    fun write(buffer: GpuBuffer, data: FloatArray)

    fun texture(spec: GpuTextureSpec): GpuTexture

    /** Copies [area] of an image into the same place of [texture]'s largest level. [image] holds the whole image, 4 bytes a texel. */
    fun write(texture: GpuTexture, area: Area, image: MemoryView)

    /** Replaces a whole [level] of [texture] with [texels], which follow one another without gaps. */
    fun write(texture: GpuTexture, level: Int, texels: IntArray)

    /** What computes [texture]'s smaller levels on the processor, or null where the GPU is to draw them. */
    fun levels(texture: GpuTexture): GpuLevels?

    fun sampler(repeats: Boolean, anisotropy: Int): GpuSampler

    /** Shaders find [slots] in group 0, or in group 1 where pipelines also use the group of the layout [after]. */
    fun layout(label: String, vararg slots: GpuSlot, after: GpuLayout? = null): GpuLayout

    /** One resource for each slot of [layout], in the same order. */
    fun bindings(layout: GpuLayout, vararg resources: GpuResource): GpuBindings

    fun shader(label: String, code: String): GpuShader

    fun pipeline(spec: GpuPipelineSpec): GpuPipeline

    fun encoder(): GpuEncoder
}

internal enum class GpuBufferUse { VERTICES, INDICES, UNIFORMS }

internal enum class GpuFormat(val srgb: Boolean = false) {
    BGRA8,
    BGRA8_SRGB(srgb = true),
    RGBA8,
    RGBA8_SRGB(srgb = true),
    R8,
    RGBA16F,
    DEPTH24,
}

internal data class GpuTextureSpec(
    val label: String,
    val width: Int,
    val height: Int,
    val format: GpuFormat,
    val levels: Int = 1,
    val samples: Int = 1,
    /** Whether passes draw into it. */
    val target: Boolean = false,
    /** Whether shaders read it. */
    val sampled: Boolean = true,
) {
    /** The bytes of a row of texels of [level]. */
    fun stride(level: Int): Long = (width shr level).coerceAtLeast(1) * (if (format == GpuFormat.RGBA16F) 8L else 4L)

    fun whole(level: Int): Area = Area(0, 0, (width shr level).coerceAtLeast(1), (height shr level).coerceAtLeast(1))
}

internal interface GpuBuffer : AutoCloseable {
    val bytes: Long
}

internal interface GpuTexture : AutoCloseable {
    val spec: GpuTextureSpec

    /** All levels. */
    val view: GpuView

    fun level(level: Int): GpuView
}

/** Keeps a texture's smaller levels in memory too, so that a small change of the image is a small change of each level. */
internal interface GpuLevels {
    /** Computes and sends what [areas] of [image], the whole largest level, change in the smaller levels. */
    fun update(image: MemoryView, areas: List<Area>)
}

/** Something a shader reads. */
internal sealed interface GpuResource {
    /** The part of [buffer] that starts at the offset given when the bindings are used. */
    class Uniforms(val buffer: GpuBuffer, val bytes: Int) : GpuResource
}

internal interface GpuView : GpuResource

internal interface GpuSampler : GpuResource

internal interface GpuLayout

internal interface GpuBindings : AutoCloseable

internal interface GpuShader

internal interface GpuPipeline

/** One binding of a [GpuLayout]. Its place in the layout is its binding number. */
internal sealed interface GpuSlot {
    /** Uniforms at an offset that is given with each use, for both stages. */
    class Uniforms(val bytes: Int) : GpuSlot

    class Sampler(val inVertexStage: Boolean = false) : GpuSlot

    class Texture(val inVertexStage: Boolean = false) : GpuSlot

    /** A texture of depths with as many samples as the main pass. */
    data object Depths : GpuSlot
}

internal enum class GpuBlend {
    NONE,
    ALPHA,

    /** Goes behind what is there. Both are light that is already dimmed by its alpha. */
    BEHIND,
}

/** What a pixel's depth is compared with: the one that was drawn before. */
internal enum class GpuDepthTest { NOT_FARTHER, SAME, NONE }

internal data class GpuDepth(
    val writes: Boolean = false,
    val test: GpuDepthTest = GpuDepthTest.NOT_FARTHER,
    val bias: Int = 0,
    val slopeBias: Float = 0f,
)

internal class GpuPipelineSpec(
    val label: String,
    val layout: GpuLayout,
    val shader: GpuShader,
    val vertexEntry: String,
    val fragmentEntry: String,
    val vertices: VertexLayout? = null,
    val lines: Boolean = false,
    /** Whether triangles are left out whose corners go clockwise as they are seen. */
    val hidesBacks: Boolean = false,
    /** Null for a pass without colours. */
    val colour: GpuFormat? = GpuFormat.BGRA8,
    val writesColour: Boolean = true,
    val blend: GpuBlend = GpuBlend.NONE,
    val depth: GpuDepth? = null,
    val samples: Int = 1,
)

internal class GpuPassSpec(
    val label: String,
    val colour: GpuView?,
    val resolve: GpuView? = null,
    /** Red, green, blue and alpha to start from, or null to keep what is there. */
    val clear: FloatArray? = null,
    /** Whether [colour] is still needed after it went to [resolve]. */
    val keepsColour: Boolean = false,
    val depth: GpuView? = null,
    /** Whether [depth] starts at the far plane, and not as the last pass left it. */
    val clearsDepth: Boolean = true,
    val keepsDepth: Boolean = false,
)

/** Records a frame. */
internal interface GpuEncoder {
    /** Only one pass is open at a time. */
    fun pass(spec: GpuPassSpec): GpuPass

    /** Hands everything recorded to the GPU. The encoder is used up afterwards. */
    fun submit()
}

internal interface GpuPass {
    fun pipeline(pipeline: GpuPipeline)

    /** [offset] is where the layout's uniforms start, for a layout that has any. */
    fun bindings(bindings: GpuBindings, offset: Int = NO_UNIFORMS, group: Int = 0)

    fun vertices(buffer: GpuBuffer)

    /** 32 bit indices. */
    fun indices(buffer: GpuBuffer)

    fun scissor(area: Area)

    fun draw(vertexCount: Int)

    fun drawIndexed(indexCount: Int, firstIndex: Int)

    fun end()

    companion object {
        const val NO_UNIFORMS = -1
    }
}

internal inline fun GpuEncoder.pass(spec: GpuPassSpec, draw: GpuPass.() -> Unit) {
    val pass = pass(spec)
    pass.draw()
    pass.end()
}
