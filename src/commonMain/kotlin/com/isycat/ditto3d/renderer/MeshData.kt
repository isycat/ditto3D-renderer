package com.isycat.ditto3d.renderer

/**
 * A triangle mesh.
 *
 * A vertex has [VERTEX_BYTES] bytes: the position as three floats, at 12 the normal as an octahedron in two signed 16 bit
 * numbers, at 20 the colour as red, green, blue and alpha bytes, and at 24 the texture coordinates as two floats. The
 * renderer reads no other bytes.
 */
public class MeshData(
    public val vertices: MemoryView,
    public val vertexCount: Int,
    /** 32 bit indices, three to a triangle, with the triangles of each run together. */
    public val indices: MemoryView,
    public val indexCount: Int,
    public val runs: List<MaterialRun> = listOf(MaterialRun(material = 0, firstIndex = 0, indexCount = indexCount)),
) {
    public companion object {
        public const val VERTEX_BYTES: Int = 48
        public const val INDEX_BYTES: Int = 4
    }
}

/** The part of a mesh's indices that is drawn with one of the materials of its [MeshDraw]. */
public data class MaterialRun(val material: Int, val firstIndex: Int, val indexCount: Int)

/** What differs in a mesh from what the renderer was last given. Ranges count vertices and indices, not bytes. */
public class MeshChange(
    public val vertices: List<IntRange> = emptyList(),
    public val indices: List<IntRange> = emptyList(),
)
