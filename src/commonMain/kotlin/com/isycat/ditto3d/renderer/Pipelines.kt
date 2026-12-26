package com.isycat.ditto3d.renderer

/** A pipeline for meshes, in one form that draws both sides of a surface and one that leaves out the backs. */
internal class Sided(val both: GpuPipeline, val front: GpuPipeline = both) {
    constructor(make: (hidesBacks: Boolean) -> GpuPipeline) : this(make(false), make(true))
}

internal class Pipelines(private val gpu: Gpu) {
    private val samples = gpu.samples

    private val backdropShader = gpu.shader("backdrop", Shaders.BACKDROP)
    private val meshShader = gpu.shader("mesh", Shaders.MESH)
    private val gridShader = gpu.shader("grid", Shaders.GRID)
    private val outlineShader = gpu.shader("outline", Shaders.OUTLINE)
    private val overlayShader = gpu.shader("overlay", Shaders.OVERLAY)
    private val bloomShader = gpu.shader("bloom", Shaders.BLOOM)
    private val mipShader = gpu.shader("mip", Shaders.MIP)

    val backdropLayout = gpu.layout("backdrop", GpuSlot.Uniforms(BACKDROP_BYTES))
    val gridLayout = gpu.layout("grid", GpuSlot.Uniforms(GRID_BYTES), GpuSlot.Sampler(), GpuSlot.Texture())
    val overlayLayout = gpu.layout("overlay", GpuSlot.Uniforms(OVERLAY_BYTES))
    val meshLayout = gpu.layout(
        "mesh",
        GpuSlot.Uniforms(MESH_BYTES),
        GpuSlot.Sampler(inVertexStage = true),
        GpuSlot.Texture(),
        GpuSlot.Texture(inVertexStage = true),
        GpuSlot.Texture(),
        GpuSlot.Texture(),
        GpuSlot.Texture(),
    )
    val outlineLayout = gpu.layout("outline", GpuSlot.Uniforms(OUTLINE_BYTES), GpuSlot.Sampler(), GpuSlot.Texture())
    val blurLayout = gpu.layout("blur", GpuSlot.Uniforms(BLUR_BYTES), GpuSlot.Sampler(), GpuSlot.Texture())
    val bloomLayout = gpu.layout("bloom", GpuSlot.Uniforms(BLUR_BYTES), GpuSlot.Sampler(), GpuSlot.Texture(), GpuSlot.Texture())
    val mipLayout = gpu.layout("mip", GpuSlot.Texture())

    val backdrop = gpu.pipeline(
        GpuPipelineSpec("backdrop", backdropLayout, backdropShader, "vs_main", "fs_main", depth = UNTESTED, samples = samples),
    )

    /** Pushed back a little, so that edges and points on the surface stay in front of it. */
    val mesh = Sided { hidesBacks -> mesh("mesh", GpuDepth(writes = true, bias = 2, slopeBias = 2f), hidesBacks) }

    /** Shows what lies behind a surface, so it leaves no side out. */
    val xray = Sided(mesh("mesh xray", GpuDepth()))
    val grid = gpu.pipeline(
        GpuPipelineSpec(
            "grid",
            gridLayout,
            gridShader,
            "vs_main",
            "fs_main",
            blend = GpuBlend.ALPHA,
            depth = GpuDepth(),
            samples = samples,
        ),
    )
    val outlineMask = Sided { hidesBacks ->
        gpu.pipeline(
            GpuPipelineSpec(
                "outline mask",
                meshLayout,
                meshShader,
                "vs_outline_mask",
                "fs_outline_mask",
                VertexLayout.MESH,
                hidesBacks = hidesBacks,
                colour = GpuFormat.R8,
            ),
        )
    }
    val outline = gpu.pipeline(
        GpuPipelineSpec(
            "outline",
            outlineLayout,
            outlineShader,
            "vs_comp",
            "fs_comp",
            blend = GpuBlend.ALPHA,
            depth = UNTESTED,
            samples = samples,
        ),
    )
    val triangles = overlay("triangles", "vs_line", "fs_line", VertexLayout.LINE)
    val planes = overlay("planes", "vs_sym", "fs_sym", VertexLayout.PLANE)
    val lines = overlay("lines", "vs_line", "fs_line", VertexLayout.LINE, lines = true)
    val points = overlay("points", "vs_point", "fs_point", VertexLayout.POINT)
    val topLines = overlay("top lines", "vs_line", "fs_line", VertexLayout.LINE, lines = true, onTop = true)
    val topPoints = overlay("top points", "vs_point", "fs_point", VertexLayout.POINT, onTop = true)
    val emission = Sided { hidesBacks ->
        gpu.pipeline(
            GpuPipelineSpec(
                "emission",
                meshLayout,
                meshShader,
                "vs_emission",
                "fs_emission",
                VertexLayout.MESH,
                hidesBacks = hidesBacks,
                colour = GpuFormat.RGBA16F,
                depth = GpuDepth(writes = true),
            ),
        )
    }
    val blur = gpu.pipeline(
        GpuPipelineSpec("blur", blurLayout, bloomShader, "vs_quad", "fs_blur", colour = GpuFormat.RGBA16F),
    )
    val bloom = gpu.pipeline(
        GpuPipelineSpec(
            "bloom",
            bloomLayout,
            bloomShader,
            "vs_quad",
            "fs_comp",
            blend = GpuBlend.SCREEN,
            depth = UNTESTED,
            samples = samples,
        ),
    )
    private val mips = HashMap<GpuFormat, GpuPipeline>()

    /** Draws a smaller level of a texture. Apps use only some of the formats, so each is made when it is needed. */
    fun mips(format: GpuFormat): GpuPipeline = mips.getOrPut(format) { mip(format) }

    private fun mesh(label: String, depth: GpuDepth, hidesBacks: Boolean = false) = gpu.pipeline(
        GpuPipelineSpec(
            label,
            meshLayout,
            meshShader,
            "vs_main",
            "fs_main",
            VertexLayout.MESH,
            hidesBacks = hidesBacks,
            blend = GpuBlend.ALPHA,
            depth = depth,
            samples = samples,
        ),
    )

    private fun overlay(
        label: String,
        vertexEntry: String,
        fragmentEntry: String,
        vertices: VertexLayout,
        lines: Boolean = false,
        onTop: Boolean = false,
    ) = gpu.pipeline(
        GpuPipelineSpec(
            label,
            overlayLayout,
            overlayShader,
            vertexEntry,
            fragmentEntry,
            vertices,
            lines,
            blend = GpuBlend.ALPHA,
            depth = if (onTop) UNTESTED else GpuDepth(),
            samples = samples,
        ),
    )

    private fun mip(format: GpuFormat) =
        gpu.pipeline(GpuPipelineSpec("mip $format", mipLayout, mipShader, "vs_main", "fs_main", colour = format))

    companion object {
        const val BACKDROP_BYTES = 64
        const val GRID_BYTES = 208
        const val OVERLAY_BYTES = 96
        const val MESH_BYTES = 160
        const val OUTLINE_BYTES = 32
        const val BLUR_BYTES = 16
        private val UNTESTED = GpuDepth(tests = false)
    }
}
