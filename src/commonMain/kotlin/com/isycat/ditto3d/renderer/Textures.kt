package com.isycat.ditto3d.renderer

/** The textures on the GPU, by the app's ids. */
internal class Textures(private val gpu: Gpu, private val pipelines: Pipelines) : AutoCloseable {
    private val entries = HashMap<Long, TextureEntry>()
    private val outdated = LinkedHashSet<TextureEntry>()

    /** Goes up whenever an id stands for another texture than before. */
    var version = 0L
        private set

    val white = plain("white", blue = 255, green = 255, red = 255)

    /** No occlusion, a roughness of 0.48 and no metal. */
    val surface = plain("surface", blue = 0, green = 122, red = 255)
    val black = plain("black", blue = 0, green = 0, red = 0)
    val flatNormal = plain("flat normal", blue = 255, green = 128, red = 128)

    operator fun get(id: Long): TextureEntry? = if (id == 0L) null else entries[id]

    fun set(id: Long, width: Int, height: Int, format: GpuFormat, pixels: MemoryView) {
        require(id != 0L) { "0 stands for no texture" }
        require(pixels.bytes >= width.toLong() * height * 4) { "Too few pixels for $width x $height" }
        val kept = entries[id]?.takeIf { it.spec.width == width && it.spec.height == height && it.spec.format == format }
        val entry = kept ?: create(id, GpuTextureSpec("texture", width, height, format, levels(width, height), target = true))
        val whole = Area(0, 0, width, height)
        gpu.write(entry.texture, whole, pixels)
        entry.isTransparent = pixels.isTransparent(width, whole)
        changed(entry, pixels, listOf(whole))
    }

    /** Sends areas with [send] and has the GPU draw what they change in the smaller levels. */
    fun update(id: Long, areas: List<Area>, isTransparent: Boolean, send: (GpuTexture) -> Unit) {
        val entry = requireNotNull(entries[id]) { "There is no texture $id" }
        send(entry.texture)
        entry.isTransparent = entry.isTransparent || isTransparent
        areas.forEach(entry::outdate)
        outdated += entry
    }

    fun update(id: Long, pixels: MemoryView, areas: List<Area>) {
        val entry = requireNotNull(entries[id]) { "There is no texture $id" }
        require(pixels.bytes >= entry.spec.width.toLong() * entry.spec.height * 4) { "Too few pixels for the whole texture" }
        val some = areas.filter { it.width > 0 && it.height > 0 }
        for (area in some) {
            require(area.x >= 0 && area.y >= 0 && area.right <= entry.spec.width && area.bottom <= entry.spec.height) {
                "$area reaches out of the texture"
            }
            gpu.write(entry.texture, area, pixels)
            entry.isTransparent = entry.isTransparent || pixels.isTransparent(entry.spec.width, area)
        }
        changed(entry, pixels, some)
    }

    private fun changed(entry: TextureEntry, pixels: MemoryView, areas: List<Area>) {
        if (areas.isEmpty() || entry.spec.levels == 1) return
        if (entry.levels != null) {
            entry.levels.update(pixels, areas)
        } else {
            areas.forEach(entry::outdate)
            outdated += entry
        }
    }

    fun remove(id: Long) {
        val entry = entries.remove(id) ?: return
        outdated -= entry
        entry.close()
        version++
    }

    /** Draws the smaller levels of every changed texture, where the processor has not computed them. */
    fun drawLevels(encoder: GpuEncoder) {
        for (entry in outdated) entry.drawLevels(encoder, gpu, pipelines)
        outdated.clear()
    }

    private fun create(id: Long, spec: GpuTextureSpec): TextureEntry {
        remove(id)
        version++
        val texture = gpu.texture(spec)
        return TextureEntry(texture, gpu.levels(texture)).also { entries[id] = it }
    }

    private fun plain(label: String, blue: Int, green: Int, red: Int): PlainTexture =
        PlainTexture(gpu.texture(GpuTextureSpec(label, 1, 1, GpuFormat.BGRA8, target = true)), red, green, blue)

    /** Fills the textures that stand in for missing ones. */
    fun drawPlain(encoder: GpuEncoder) {
        for (plain in listOf(white, surface, black, flatNormal)) {
            val clear = floatArrayOf(plain.red / 255f, plain.green / 255f, plain.blue / 255f, 1f)
            encoder.pass(GpuPassSpec(plain.texture.spec.label, plain.texture.view, clear = clear)) {}
        }
    }

    override fun close() {
        entries.values.forEach { it.close() }
        listOf(white, surface, black, flatNormal).forEach { it.texture.close() }
    }

    private fun levels(width: Int, height: Int): Int = Int.SIZE_BITS - maxOf(width, height).countLeadingZeroBits()
}

internal class PlainTexture(val texture: GpuTexture, val red: Int, val green: Int, val blue: Int)

internal class TextureEntry(val texture: GpuTexture, val levels: GpuLevels?) : AutoCloseable {
    val spec: GpuTextureSpec get() = texture.spec

    /** Whether a texel's alpha is below 255. An update can only make it so: finding out more would take the whole image. */
    var isTransparent = false
    private val changed = ArrayList<Area>()
    private var largerLevels: List<GpuBindings> = emptyList()

    fun outdate(area: Area) {
        val whole = area.width == spec.width && area.height == spec.height
        if (!whole && changed.size < MOST_AREAS) {
            changed += area
            return
        }
        val union = changed.fold(area, Area::plus)
        changed.clear()
        changed += union
    }

    fun drawLevels(encoder: GpuEncoder, gpu: Gpu, pipelines: Pipelines) {
        if (largerLevels.isEmpty()) {
            largerLevels = List(spec.levels - 1) { gpu.bindings(pipelines.mipLayout, texture.level(it)) }
        }
        for (level in 1 until spec.levels) {
            val width = (spec.width shr level).coerceAtLeast(1)
            val height = (spec.height shr level).coerceAtLeast(1)
            for (i in changed.indices) changed[i] = changed[i].halved(width, height)
            val whole = changed.any { it.width == width && it.height == height }
            encoder.pass(GpuPassSpec("mip", texture.level(level), clear = if (whole) CLEAR else null)) {
                pipeline(pipelines.mips(spec.format))
                bindings(largerLevels[level - 1])
                if (whole) {
                    draw(3)
                } else {
                    for (area in changed) {
                        scissor(area)
                        draw(3)
                    }
                }
            }
        }
        changed.clear()
    }

    override fun close() {
        largerLevels.forEach { it.close() }
        texture.close()
    }

    private companion object {
        const val MOST_AREAS = 32
        val CLEAR = FloatArray(4)
    }
}
