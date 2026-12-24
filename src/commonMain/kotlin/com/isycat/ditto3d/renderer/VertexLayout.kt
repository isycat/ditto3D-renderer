package com.isycat.ditto3d.renderer

internal enum class VertexFormat { FLOAT, FLOAT2, FLOAT3, FLOAT4, SNORM16_2, UNORM8_4 }

internal class VertexAttribute(val location: Int, val offset: Int, val format: VertexFormat)

internal enum class VertexLayout(val stride: Int, vararg val attributes: VertexAttribute) {
    MESH(
        MeshData.VERTEX_BYTES,
        VertexAttribute(0, 0, VertexFormat.FLOAT3),
        VertexAttribute(1, 12, VertexFormat.SNORM16_2),
        VertexAttribute(2, 20, VertexFormat.UNORM8_4),
        VertexAttribute(3, 24, VertexFormat.FLOAT2),
    ),
    MESH_POSITION_UV(
        MeshData.VERTEX_BYTES,
        VertexAttribute(0, 0, VertexFormat.FLOAT3),
        VertexAttribute(3, 24, VertexFormat.FLOAT2),
    ),
    LINE(
        28,
        VertexAttribute(0, 0, VertexFormat.FLOAT3),
        VertexAttribute(1, 12, VertexFormat.FLOAT4),
    ),
    POINT(
        40,
        VertexAttribute(0, 0, VertexFormat.FLOAT3),
        VertexAttribute(1, 12, VertexFormat.FLOAT2),
        VertexAttribute(2, 20, VertexFormat.FLOAT4),
        VertexAttribute(3, 36, VertexFormat.FLOAT),
    ),
    PLANE(
        48,
        VertexAttribute(0, 0, VertexFormat.FLOAT3),
        VertexAttribute(1, 12, VertexFormat.FLOAT3),
        VertexAttribute(2, 24, VertexFormat.FLOAT2),
        VertexAttribute(3, 32, VertexFormat.FLOAT4),
    ),
}
