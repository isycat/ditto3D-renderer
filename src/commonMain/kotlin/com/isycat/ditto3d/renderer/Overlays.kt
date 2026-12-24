package com.isycat.ditto3d.renderer

/** What an app draws over its meshes: handles, edges, points and brushes. In the order of drawing. */
public class Overlays(
    /** Position and colour, 7 floats a vertex. Hidden behind meshes. */
    public val triangles: OverlayVertices = OverlayVertices.NONE,
    /** Triangles of position, normal, place on the plane and colour, 12 floats a vertex. Hidden behind meshes. */
    public val planes: OverlayVertices = OverlayVertices.NONE,
    /** Position and colour, 7 floats a vertex. Hidden behind meshes. */
    public val lines: OverlayVertices = OverlayVertices.NONE,
    /** Round points as two triangles each: centre, corner, colour and size in pixels, 10 floats a vertex. Hidden behind meshes. */
    public val points: OverlayVertices = OverlayVertices.NONE,
    /** Like [lines], over everything. */
    public val topLines: OverlayVertices = OverlayVertices.NONE,
    /** Like [points], over everything. */
    public val topPoints: OverlayVertices = OverlayVertices.NONE,
)

public class OverlayVertices private constructor(
    internal val floats: FloatArray?,
    internal val memory: MemoryView?,
    internal val version: Long,
) {
    /** Vertices with the same [version] and size as in the last frame are not sent again. 0 always sends them. */
    public constructor(floats: FloatArray, version: Long = 0) : this(floats, null, version)

    public constructor(memory: MemoryView, version: Long = 0) : this(null, memory, version)

    internal val bytes: Long get() = memory?.bytes ?: ((floats?.size ?: 0) * 4L)

    public companion object {
        public val NONE: OverlayVertices = OverlayVertices(FloatArray(0))
    }
}
