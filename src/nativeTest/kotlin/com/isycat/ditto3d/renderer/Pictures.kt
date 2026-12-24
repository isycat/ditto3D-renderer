package com.isycat.ditto3d.renderer

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Runs [test] with a renderer, or not at all on a machine without Vulkan or Metal. Fails on anything WebGPU rejects. */
internal fun withRenderer(test: (Renderer) -> Unit) {
    val rejected = mutableListOf<String>()
    val renderer = Renderer.open { rejected += it }
    if (renderer == null) {
        println("Skipped: there is no Vulkan or Metal here")
        return
    }
    renderer.use(test)
    check(rejected.isEmpty()) { rejected.joinToString("\n") }
}

internal fun <T> ByteArray.view(use: (MemoryView) -> T): T = usePinned { use(MemoryView(it.addressOf(0), size.toLong())) }

internal fun <T> IntArray.view(use: (MemoryView) -> T): T = usePinned { use(MemoryView(it.addressOf(0), size * 4L)) }

internal class Picture(val width: Int, val height: Int) {
    val bytes = ByteArray(width * height * 4)

    fun <T> target(use: (PixelTarget) -> T): T = bytes.usePinned { use(PixelTarget(it.addressOf(0), bytes.size.toLong())) }

    /** Red, green and blue from 0 to 255. */
    fun pixel(x: Int, y: Int): List<Int> {
        val at = (y * width + x) * 4
        return listOf(bytes[at + 2], bytes[at + 1], bytes[at]).map { it.toInt() and 0xFF }
    }

    fun mean(channel: Int): Double = (0 until width * height).sumOf { pixel(it % width, it / width)[channel] }.toDouble() / (width * height)

    /** The largest difference between two pixels at the same place. */
    fun differenceTo(other: Picture): Int = bytes.indices.maxOf { abs((bytes[it].toInt() and 0xFF) - (other.bytes[it].toInt() and 0xFF)) }
}

internal fun FrameReader.picture(frame: Frame, draws: List<MeshDraw>, overlays: Overlays = Overlays()): Picture =
    Picture(frame.width, frame.height).also { picture -> picture.target { render(frame, draws, overlays, it) } }

/** A frame whose camera looks along -Z at the square from -1 to 1. */
internal fun flatFrame(
    width: Int = 64,
    height: Int = 64,
    shading: Shading = Shading.STUDIO,
    channel: Channel? = null,
    grid: Grid? = null,
    bloom: Boolean = false,
    scale: Float = 1f,
): Frame = Frame(
    width,
    height,
    Camera(
        viewProjection = floatArrayOf(scale, 0f, 0f, 0f, 0f, scale, 0f, 0f, 0f, 0f, -0.1f, 0f, 0f, 0f, 0f, 1f),
        position = floatArrayOf(0f, 0f, 5f),
        viewDirection = floatArrayOf(0f, 0f, 1f),
        right = floatArrayOf(1f, 0f, 0f),
        up = floatArrayOf(0f, 1f, 0f),
        distance = 5f,
        orthographic = true,
    ),
    Background(top = floatArrayOf(0f, 0f, 0f, 1f), bottom = floatArrayOf(0f, 0f, 0f, 1f)),
    grid = grid,
    shading = shading,
    channel = channel,
    bloom = bloom,
)

/** Vertices as [MeshData] describes them. */
internal class TestMesh(vertexCount: Int, val indices: IntArray) {
    val vertices = IntArray(vertexCount * MeshData.VERTEX_BYTES / 4)
    val vertexCount: Int get() = vertices.size * 4 / MeshData.VERTEX_BYTES

    fun set(vertex: Int, x: Float, y: Float, z: Float, u: Float = 0f, v: Float = 0f) {
        val at = vertex * MeshData.VERTEX_BYTES / 4
        vertices[at] = x.toRawBits()
        vertices[at + 1] = y.toRawBits()
        vertices[at + 2] = z.toRawBits()
        // The normal is +Z: 0 and 1 as signed 16 bit numbers.
        vertices[at + 3] = 32767 shl 16
        vertices[at + 5] = 0xFF808080.toInt()
        vertices[at + 6] = u.toRawBits()
        vertices[at + 7] = v.toRawBits()
    }

    fun <T> data(runs: List<MaterialRun>? = null, use: (MeshData) -> T): T = vertices.view { vertexView ->
        indices.view { indexView ->
            use(MeshData(vertexView, vertexCount, indexView, indices.size, runs ?: listOf(MaterialRun(0, 0, indices.size))))
        }
    }
}

/** The square from -[size] to [size], facing the camera, with the texture upright on it. */
internal fun square(size: Float = 1f): TestMesh = TestMesh(4, intArrayOf(0, 1, 2, 0, 2, 3)).apply {
    set(0, -size, -size, 0f, 0f, 0f)
    set(1, size, -size, 0f, 1f, 0f)
    set(2, size, size, 0f, 1f, 1f)
    set(3, -size, size, 0f, 0f, 1f)
}

/** A flat disc of many triangles. */
internal fun disc(corners: Int, radius: Float): TestMesh {
    val mesh = TestMesh(corners + 1, IntArray(corners * 3) { i -> intArrayOf(0, i / 3 + 1, (i / 3 + 1) % corners + 1)[i % 3] })
    mesh.set(0, 0f, 0f, 0f)
    for (i in 0 until corners) {
        val angle = 2 * PI * i / corners
        mesh.set(i + 1, (radius * cos(angle)).toFloat(), (radius * sin(angle)).toFloat(), 0f)
    }
    return mesh
}
