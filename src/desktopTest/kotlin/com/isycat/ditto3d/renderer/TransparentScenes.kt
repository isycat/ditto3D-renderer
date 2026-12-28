package com.isycat.ditto3d.renderer

import kotlin.math.abs
import kotlin.math.pow
import kotlin.test.assertTrue

/** Blue, green and red bytes, from the lowest. */
internal val COLOURS = intArrayOf(0xE03020, 0x20C040, 0x3040E0, 0xD0C020, 0x20C0D0)
internal val BLACK = listOf(0, 0, 0)
internal const val HALF = 0x80 / 255.0
internal const val VERTEX_INTS = MeshData.VERTEX_BYTES / 4

internal val solidFrame = flatFrame(shading = Shading.SOLID)

/** Draws with one sample a pixel and with four, because layers are found for each sample. */
internal fun withReaders(test: (Renderer, FrameReader) -> Unit) {
    for (samples in listOf(1, 4)) withRenderer(samples) { renderer -> FrameReader(renderer).use { test(renderer, it) } }
}

internal fun draw(i: Int) = MeshDraw(i + 1L, listOf(Material(baseColour = i + 1L)))

internal fun Renderer.colour(i: Int, alpha: Int) =
    intArrayOf(COLOURS[i] or (alpha shl 24)).view { setTexture(i + 1L, 1, 1, it, colour = true) }

internal fun FrameReader.alone(renderer: Renderer, i: Int, mesh: TestMesh): List<Int> {
    mesh.data { renderer.setMesh(i + 1L, it) }
    return alone(renderer, i)
}

/** What the middle of the mesh [i] looks like in its opaque colour, which it keeps. */
internal fun FrameReader.alone(renderer: Renderer, i: Int): List<Int> {
    renderer.colour(i, alpha = 0xFF)
    return picture(solidFrame, listOf(draw(i))).pixel(32, 32)
}

/** Light over light, as sRGB numbers. */
internal fun mix(behind: List<Int>, front: List<Int>, alpha: Double): List<Int> = List(3) {
    val light = light(behind[it]) * (1 - alpha) + light(front[it]) * alpha
    ((if (light <= 0.0031308) light * 12.92 else 1.055 * light.pow(1 / 2.4) - 0.055) * 255 + 0.5).toInt()
}

internal fun light(number: Int): Double = (number / 255.0).let { if (it <= 0.04045) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }

internal fun assertNear(wanted: List<Int>, actual: List<Int>, message: String) =
    assertTrue((0..2).all { abs(wanted[it] - actual[it]) <= 3 }, "$message: $actual is not $wanted")
