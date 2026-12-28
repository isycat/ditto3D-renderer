package com.isycat.ditto3d.renderer

/** [array] is a `Uint8Array`, over a WebAssembly library's memory for example. */
public actual class MemoryView(internal val array: JsAny) {
    public actual val bytes: Long = byteLength(array).toLong()
}

private fun byteLength(array: JsAny): Double = js("array.byteLength")

internal actual fun MemoryView.isTransparent(width: Int, area: Area): Boolean =
    (area.y until area.bottom).any { y -> isTransparent(array, first = y * width + area.x, count = area.width) }

/** The same for texels that follow one another without gaps. */
internal fun MemoryView.isTransparent(): Boolean = (bytes / 4).toInt().let { isTransparent(array, first = 0, count = it) }

private fun isTransparent(image: JsAny, first: Int, count: Int): Boolean = js(
    """{
            const start = first * 4 + 3, end = start + count * 4;
            for (let i = start; i < end; i += 4) if (image[i] !== 255) return true;
            return false;
        }""",
)
