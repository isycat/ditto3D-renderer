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
        bound.values.forEach {
            it.surface.close()
            it.emission.close()
        }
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
        val emissionView = emission.orElse(textures.black)
        return BoundMaterial(
            surface = gpu.bindings(
                pipelines.meshLayout,
                GpuResource.Uniforms(buffer, Pipelines.MESH_BYTES),
                sampler,
                baseColour.orElse(textures.white),
                surface.orElse(textures.surface),
                emissionView,
                normal.orElse(textures.flatNormal),
                lobes.orElse(textures.black),
            ),
            emission = gpu.bindings(
                pipelines.emissionLayout,
                GpuResource.Uniforms(buffer, Pipelines.EMISSION_BYTES),
                sampler,
                emissionView,
            ),
            baseColour = baseColour.colourFlag(),
            surfaceFlag = if (surface != null) 1 else 0,
            emissionFlag = emission.colourFlag(),
            normal = if (normal != null) 1 else 0,
            lobes = if (lobes != null) 1 else 0,
            columns = material.columns.coerceAtLeast(1),
            rows = material.rows.coerceAtLeast(1),
        )
    }

    private fun TextureEntry?.orElse(plain: PlainTexture): GpuView = (this?.texture ?: plain.texture).view

    /** 0 for no texture, 1 if reading it gives sRGB numbers and 2 if it gives light. */
    private fun TextureEntry?.colourFlag(): Int = when (this?.spec?.format) {
        null -> 0
        GpuFormat.BGRA8_SRGB -> 2
        else -> 1
    }

    private companion object {
        const val ANISOTROPY = 4
    }
}

/** A material's bindings, and what its uniforms tell the shaders about its textures. */
internal class BoundMaterial(
    val surface: GpuBindings,
    val emission: GpuBindings,
    val baseColour: Int,
    val surfaceFlag: Int,
    val emissionFlag: Int,
    val normal: Int,
    val lobes: Int,
    val columns: Int,
    val rows: Int,
) {
    val glows: Boolean get() = emissionFlag != 0
}
