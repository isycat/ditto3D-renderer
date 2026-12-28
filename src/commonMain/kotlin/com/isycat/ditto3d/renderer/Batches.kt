package com.isycat.ditto3d.renderer

/** One draw call. */
internal class Batch {
    var meshId = 0L
    lateinit var mesh: MeshEntry
    lateinit var material: BoundMaterial
    var firstIndex = 0
    var indexCount = 0
    var hidesBacks = false

    /** Whether something behind it may show through it. */
    var isTransparent = false

    /** Where its uniforms start for the main pass, and for the pass that draws what glows. */
    var uniforms = 0
    var selected = false
}

/** The draw calls of a frame. The objects are used again by the next frame. */
internal class Batches {
    val all = ArrayList<Batch>()
    var size = 0
        private set

    fun clear() {
        size = 0
    }

    fun add(): Batch {
        if (size == all.size) all += Batch()
        return all[size++]
    }

    inline fun forEach(use: (Batch) -> Unit) {
        for (i in 0 until size) use(all[i])
    }

    inline fun any(test: (Batch) -> Boolean): Boolean {
        forEach { if (test(it)) return true }
        return false
    }
}

internal class LongList {
    private var values = LongArray(64)
    private var size = 0

    fun add(value: Long) {
        if (size == values.size) values = values.copyOf(size * 2)
        values[size++] = value
    }

    fun clear() {
        size = 0
    }

    override fun equals(other: Any?): Boolean {
        if (other !is LongList || other.size != size) return false
        for (i in 0 until size) if (values[i] != other.values[i]) return false
        return true
    }

    override fun hashCode(): Int = values.take(size).hashCode()
}
