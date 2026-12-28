package com.isycat.ditto3d.renderer

/** Binds materials to their textures, and keeps the bindings for the next frames. */
internal class MaterialBindings(
    private val gpu: Gpu,
    private val pipelines: Pipelines,
    private val textures: Textures,
    private val uniforms: Uniforms,
) {
    private val bound = HashMap<Material, BoundMaterial>()
    private var texturesVersion = -1L
    private val tiled = gpu.sampler(repeats = true, anisotropy = ANISOTROPY)
    private val clamped = gpu.sampler(repeats = false, anisotropy = ANISOTROPY)

    operator fun get(material: Material): BoundMaterial {
        if (texturesVersion != textures.version) {
            clear()
            texturesVersion = textures.version
        }
        return bound.getOrPut(material) { bind(material) }
    }

    fun clear() {
        bound.values.forEach { it.bindings.close() }
        bound.clear()
    }

    private fun bind(material: Material): BoundMaterial {
        val buffer = checkNotNull(uniforms.buffer)
        val baseColour = textures[material.baseColour]
        val surface = textures[material.surface]
        val emission = textures[material.emission]
        val normal = textures[material.normal]
        val lobes = textures[material.lobes]
        // One tile repeats beyond the unit square, as it does while painting and baking. UDIM tiles do not.
        val sampler = if (material.columns <= 1 && material.rows <= 1) tiled else clamped
        return BoundMaterial(
            base = baseColour,
            bindings = gpu.bindings(
                pipelines.meshLayout,
                GpuResource.Uniforms(buffer, Pipelines.MESH_BYTES),
                sampler,
                baseColour.orElse(textures.white),
                surface.orElse(textures.surface),
                emission.orElse(textures.black),
                normal.orElse(textures.flatNormal),
                lobes.orElse(textures.black),
            ),
            baseColour = baseColour.colourFlag(),
            surfaceFlag = if (surface != null) 1 else 0,
            emissionFlag = emission.colourFlag().let { if (it != 0 && material.emissionStrength) it + STRENGTH_FLAG else it },
            normal = if (normal != null) 1 else 0,
            lobes = if (lobes != null) 1 else 0,
            columns = material.columns.coerceAtLeast(1),
            rows = material.rows.coerceAtLeast(1),
        )
    }

    private fun TextureEntry?.orElse(plain: PlainTexture): GpuView = (this?.texture ?: plain.texture).view

    /** 0 for no texture, 1 if reading it gives sRGB numbers and 2 if it gives light. */
    private fun TextureEntry?.colourFlag(): Int = when (this?.spec?.format?.srgb) {
        null -> 0
        true -> 2
        false -> 1
    }

    private companion object {
        const val ANISOTROPY = 4
        const val STRENGTH_FLAG = 4
    }
}

/** A material's bindings, and what its uniforms tell the shaders about its textures. */
internal class BoundMaterial(
    private val base: TextureEntry?,
    val bindings: GpuBindings,
    val baseColour: Int,
    val surfaceFlag: Int,
    val emissionFlag: Int,
    val normal: Int,
    val lobes: Int,
    val columns: Int,
    val rows: Int,
) {
    /** Whether something shows through its colours. An update of the texture can change that. */
    val isTransparent: Boolean get() = base?.isTransparent == true
    val glows: Boolean get() = emissionFlag != 0
}
