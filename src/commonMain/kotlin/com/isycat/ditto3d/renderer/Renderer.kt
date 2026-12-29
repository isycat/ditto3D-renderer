package com.isycat.ditto3d.renderer

/**
 * Draws meshes. It keeps the meshes and textures an app gives it on the GPU, by ids the app chooses.
 *
 * Use it from one thread at a time.
 */
public class Renderer internal constructor(internal val gpu: Gpu) : AutoCloseable {
    private val pipelines = Pipelines(gpu)
    private val meshes = Meshes(gpu)
    internal val textures = Textures(gpu, pipelines)
    private val painter = FramePainter(gpu, pipelines, meshes, textures)

    /** The graphics API and the device, such as "Vulkan (GeForce RTX 4090)". */
    public val name: String get() = gpu.name

    /** How much of meshes was sent to the GPU so far. */
    public val sentMeshBytes: Long get() = meshes.sentBytes

    /** How much of overlays was sent to the GPU so far. */
    public val sentOverlayBytes: Long get() = painter.sentOverlayBytes

    /** How often the selection's outline was drawn anew, and not kept from the frame before. */
    internal val outlineMasksDrawn: Int get() = painter.outlineMasksDrawn

    /** How often the grid's spots were worked out anew, and not kept from the frame before. */
    internal val gridSpotUpdates: Int get() = painter.gridSpotUpdates

    private var isClosed = false

    init {
        val encoder = gpu.encoder()
        textures.drawPlain(encoder)
        encoder.submit()
    }

    public fun setMesh(id: Long, data: MeshData): Unit = meshes.set(id, data)

    /** Like [setMesh], but sends only what [change] names. [data] is the whole mesh, for when that does not fit or is not there. */
    public fun updateMesh(id: Long, data: MeshData, change: MeshChange): Unit = meshes.update(id, data, change)

    /** Moves vertices of a mesh whose triangles stay. [vertices] is the whole mesh's, of which [ranges] are sent. */
    public fun updateVertices(id: Long, vertices: MemoryView, ranges: List<IntRange>): Unit = meshes.updateVertices(id, vertices, ranges)

    public fun removeMesh(id: Long): Unit = meshes.remove(id)

    /** Moves the vertices from [first] on of a mesh whose triangles stay. [vertices] are only those. */
    public fun replaceVertices(id: Long, first: Int, vertices: MemoryView): Unit = meshes.replaceVertices(id, first, vertices)

    /**
     * [pixels] are rows from the top, 4 bytes a pixel in the given [order]. [colour] says that they are sRGB colours, and
     * not plain numbers such as roughness or normals.
     */
    public fun setTexture(id: Long, width: Int, height: Int, pixels: MemoryView, colour: Boolean, order: PixelOrder = PixelOrder.BGRA) {
        val format = when (order) {
            PixelOrder.BGRA -> if (colour) GpuFormat.BGRA8_SRGB else GpuFormat.BGRA8
            PixelOrder.RGBA -> if (colour) GpuFormat.RGBA8_SRGB else GpuFormat.RGBA8
        }
        textures.set(id, width, height, format, pixels)
    }

    /** Sends [areas] of a texture again. [pixels] is the whole texture. */
    public fun updateTexture(id: Long, pixels: MemoryView, areas: List<Area>): Unit = textures.update(id, pixels, areas)

    public fun removeTexture(id: Long): Unit = textures.remove(id)

    /** Draws into [picture], records what [finish] adds and hands all of it to the GPU. */
    internal fun draw(frame: Frame, draws: List<MeshDraw>, overlays: Overlays, picture: GpuView, finish: (GpuEncoder) -> Unit = {}) {
        val encoder = gpu.encoder()
        textures.drawLevels(encoder)
        painter.paint(encoder, frame, draws, overlays, picture)
        finish(encoder)
        encoder.submit()
    }

    /** Gives back everything on the GPU, and the GPU itself. Closing it again does nothing. */
    override fun close() {
        if (isClosed) return
        isClosed = true
        painter.close()
        textures.close()
        meshes.close()
        gpu.close()
    }

    public companion object
}

/** The order of a pixel's bytes. The last one is alpha. */
public enum class PixelOrder { BGRA, RGBA }
