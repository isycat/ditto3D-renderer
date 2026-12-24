package com.isycat.ditto3d.renderer

import com.isycat.ditto3d.renderer.wgpu.*
import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_BYTE
import java.lang.foreign.ValueLayout.JAVA_DOUBLE
import java.lang.foreign.ValueLayout.JAVA_FLOAT
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.foreign.ValueLayout.JAVA_LONG

/** Runs [use] with memory that is freed when it returns. What is allocated from it is all zeros. */
internal inline fun <T> scoped(use: Arena.() -> T): T = Arena.ofConfined().use { it.use() }

/** A C struct of [bytes], one of the generated `_SIZE` constants. Fields are set at the generated offsets. */
internal fun Arena.struct(bytes: Long): MemorySegment = allocate(bytes, Long.SIZE_BYTES.toLong())

internal operator fun MemorySegment.set(field: Long, value: Int): Unit = set(JAVA_INT, field, value)

internal operator fun MemorySegment.set(field: Long, value: Long): Unit = set(JAVA_LONG, field, value)

internal operator fun MemorySegment.set(field: Long, value: Float): Unit = set(JAVA_FLOAT, field, value)

internal operator fun MemorySegment.set(field: Long, value: Double): Unit = set(JAVA_DOUBLE, field, value)

internal operator fun MemorySegment.set(field: Long, value: MemorySegment): Unit = set(ADDRESS, field, value)

/** Points the string at [field] of [struct] to a copy of [value] that lives as long as this arena. */
internal fun Arena.text(struct: MemorySegment, field: Long, value: String) {
    val bytes = value.encodeToByteArray()
    struct[field + WGPUStringView_data] = allocate(bytes.size.toLong()).copyFrom(MemorySegment.ofArray(bytes))
    struct[field + WGPUStringView_length] = bytes.size.toLong()
}

/** The text of a WGPUStringView at [field]. */
internal fun MemorySegment.text(field: Long = 0): String {
    val data = get(JAVA_LONG, field + WGPUStringView_data)
    val length = get(JAVA_LONG, field + WGPUStringView_length)
    if (data == 0L || length == 0L) return ""
    return MemorySegment.ofAddress(data).reinterpret(length).toArray(JAVA_BYTE).decodeToString()
}

/** wgpu's object at this address, after a call that gives null when it fails. */
internal fun Long.orFail(): Long = also { check(it != 0L) { "WebGPU made nothing" } }
