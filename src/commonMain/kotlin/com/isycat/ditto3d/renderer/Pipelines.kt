package com.isycat.ditto3d.renderer

/** A pipeline for meshes, in one form that draws both sides of a surface and one that leaves out the backs. */
internal class Sided(val both: GpuPipeline, val front: GpuPipeline = both) {
    constructor(make: (hidesBacks: Boolean) -> GpuPipeline) : this(make(false), make(true))
}

internal class Pipelines(private val gpu: Gpu) {
    private val samples = gpu.samples

    private val backdropShader = gpu.shader("backdrop", Shaders.GROUND + Shaders.BACKDROP)
    private val meshShader = gpu.shader("mesh", samplesOf(gpu.samples) + Shaders.MESH)
    private val gridShader = gpu.shader("grid", Shaders.GROUND + Shaders.GRID)
    private val outlineShader = gpu.shader("outline", Shaders.OUTLINE)
    private val overlayShader = gpu.shader("overlay", Shaders.OVERLAY)
    private val bloomShader = gpu.shader("bloom", Shaders.BLOOM)
    private val throughShader = gpu.shader("through", Shaders.THROUGH + Shaders.SHINE)
    private val mipShader = gpu.shader("mip", Shaders.MIP)

    val backdropLayout = gpu.layout("backdrop", GpuSlot.Uniforms(BACKDROP_BYTES), GpuSlot.Sampler(), GpuSlot.Texture())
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

    /** The depths of the last layer of transparent surfaces and of what is opaque, beside a material's own bindings. */
    val layerLayout = gpu.layout("layer", GpuSlot.Depths, GpuSlot.Depths, after = meshLayout)
    val throughLayout = gpu.layout("through", GpuSlot.Texture(), GpuSlot.Texture())
    val outlineLayout = gpu.layout("outline", GpuSlot.Uniforms(OUTLINE_BYTES), GpuSlot.Sampler(), GpuSlot.Texture())
    val blurLayout = gpu.layout("blur", GpuSlot.Uniforms(BLUR_BYTES), GpuSlot.Sampler(), GpuSlot.Texture(), GpuSlot.Texture())
    val shineLayout = gpu.layout("shine", GpuSlot.Texture(), GpuSlot.Texture(), GpuSlot.Sampler(), GpuSlot.Texture())
    val mipLayout = gpu.layout("mip", GpuSlot.Texture())

    val backdrop = gpu.pipeline(
        GpuPipelineSpec("backdrop", backdropLayout, backdropShader, "vs_main", "fs_main", depth = UNTESTED, samples = samples),
    )

    /** Pushed back a little, so that edges and points on the surface stay in front of it. */
    val mesh = Sided { hidesBacks -> mesh("mesh", GpuDepth(writes = true, bias = 2, slopeBias = 2f), hidesBacks) }

    /** Shows what lies behind a surface, so it leaves no side out. */
    val xray = Sided(mesh("mesh xray", GpuDepth()))

    /** The opaque parts of materials that let light through elsewhere. */
    val opaqueParts = Sided { hidesBacks ->
        mesh("opaque parts", GpuDepth(writes = true, bias = 2, slopeBias = 2f), hidesBacks, "fs_opaque_parts", GpuBlend.NONE)
    }
    val firstLayer = Sided { hidesBacks -> layer("first layer", "fs_first_layer", GpuDepth(writes = true), hidesBacks, colour = null) }
    val nextLayer = Sided { hidesBacks -> layer("next layer", "fs_next_layer", GpuDepth(writes = true), hidesBacks, colour = null) }
    val layer = Sided { hidesBacks -> layer("layer", "fs_layer", GpuDepth(test = GpuDepthTest.SAME), hidesBacks) }
    val rest = Sided { hidesBacks -> layer("rest", "fs_rest", depth = null, hidesBacks) }

    /** Only the depth of transparent surfaces, so that edges and points behind them stay hidden. */
    val covers = Sided { hidesBacks ->
        mesh("covers", GpuDepth(writes = true, bias = 2, slopeBias = 2f), hidesBacks, "fs_covers", GpuBlend.NONE, writesColour = false)
    }
    val through = gpu.pipeline(
        GpuPipelineSpec(
            "through",
            throughLayout,
            throughShader,
            "vs_cover",
            if (samples > 1) "fs_changed" else "fs_whole",
            depth = UNTESTED,
            samples = samples,
        ),
    )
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
    val emission = Sided { hidesBacks -> emission("emission", GpuDepth(writes = true), GpuBlend.NONE, hidesBacks) }

    /** The light of transparent surfaces, over that of what shows through them. */
    val emissionThrough = Sided { hidesBacks -> emission("emission through", GpuDepth(), GpuBlend.ALPHA, hidesBacks) }
    val halve = bloom("halve", "fs_halve")
    val blur = bloom("blur", "fs_blur")

    /** Blurs too, and adds the next smaller size. */
    val sum = bloom("sum", "fs_sum")
    val shine = shine("shine", "fs_shine")

    /** Does the work of [through] too. */
    val shineLayers = shine("shine layers", "fs_shine_layers")
    private val mips = HashMap<GpuFormat, GpuPipeline>()

    /** Draws a smaller level of a texture. Apps use only some of the formats, so each is made when it is needed. */
    fun mips(format: GpuFormat): GpuPipeline = mips.getOrPut(format) { mip(format) }

    private fun mesh(
        label: String,
        depth: GpuDepth,
        hidesBacks: Boolean = false,
        fragmentEntry: String = "fs_main",
        blend: GpuBlend = GpuBlend.ALPHA,
        writesColour: Boolean = true,
    ) = gpu.pipeline(
        GpuPipelineSpec(
            label,
            meshLayout,
            meshShader,
            "vs_main",
            fragmentEntry,
            VertexLayout.MESH,
            hidesBacks = hidesBacks,
            writesColour = writesColour,
            blend = blend,
            depth = depth,
            samples = samples,
        ),
    )

    private fun emission(label: String, depth: GpuDepth, blend: GpuBlend, hidesBacks: Boolean) = gpu.pipeline(
        GpuPipelineSpec(
            label,
            meshLayout,
            meshShader,
            "vs_emission",
            "fs_emission",
            VertexLayout.MESH,
            hidesBacks = hidesBacks,
            colour = GpuFormat.RGBA16F,
            blend = blend,
            depth = depth,
            samples = BloomTargets.SAMPLES,
        ),
    )

    private fun bloom(label: String, fragmentEntry: String) =
        gpu.pipeline(GpuPipelineSpec(label, blurLayout, bloomShader, "vs_quad", fragmentEntry, colour = GpuFormat.RGBA16F))

    private fun shine(label: String, fragmentEntry: String) = gpu.pipeline(
        GpuPipelineSpec(label, shineLayout, throughShader, "vs_cover", fragmentEntry, depth = UNTESTED, samples = samples),
    )

    private fun layer(
        label: String,
        fragmentEntry: String,
        depth: GpuDepth?,
        hidesBacks: Boolean,
        colour: GpuFormat? = GpuFormat.BGRA8_SRGB,
    ) = gpu.pipeline(
        GpuPipelineSpec(
            label,
            layerLayout,
            meshShader,
            "vs_main",
            fragmentEntry,
            VertexLayout.MESH,
            hidesBacks = hidesBacks,
            colour = colour,
            blend = if (colour == null) GpuBlend.NONE else GpuBlend.BEHIND,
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
        const val BACKDROP_BYTES = 160
        const val GRID_BYTES = 208
        const val OVERLAY_BYTES = 96
        const val MESH_BYTES = 160
        const val OUTLINE_BYTES = 32
        const val BLUR_BYTES = 32 + Blur.MOST_NUMBERS * 4
        private val UNTESTED = GpuDepth(test = GpuDepthTest.NONE)

        private fun samplesOf(samples: Int) =
            "const SAMPLES: i32 = $samples;\nalias Depths = texture_depth_${if (samples > 1) "multisampled_" else ""}2d;\n"
    }
}
