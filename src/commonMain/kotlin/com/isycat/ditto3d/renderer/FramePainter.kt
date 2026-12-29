package com.isycat.ditto3d.renderer

import kotlin.math.hypot
import kotlin.math.roundToInt

/** Turns a [Frame] into render passes. */
internal class FramePainter(private val gpu: Gpu, private val pipelines: Pipelines, private val meshes: Meshes, textures: Textures) :
    AutoCloseable {
    private val uniforms = Uniforms(gpu)
    private val clampedSampler = gpu.sampler(repeats = false, anisotropy = 1)
    private val materials = MaterialBindings(gpu, pipelines, textures, uniforms)
    private val overlayLayers = OverlayLayers(gpu, pipelines)
    private val spots = SpotTexture(gpu)
    private val batches = Batches()

    private var fixed: FixedBindings? = null
    private var targets: Targets? = null
    private var sized: SizedBindings? = null
    private var outlineMaskKey = LongList()
    private var spareKey = LongList()

    val sentOverlayBytes: Long get() = overlayLayers.sentBytes

    val gridSpotUpdates: Int get() = spots.updates

    var outlineMasksDrawn = 0
        private set

    fun paint(encoder: GpuEncoder, frame: Frame, draws: List<MeshDraw>, overlays: Overlays, picture: GpuView) {
        val targets = targets(frame)
        frame.shownGrid?.spots?.let(spots::update)
        startUniforms(draws)
        val setup = Setup(
            targets,
            fixed ?: FixedBindings().also { fixed = it },
            sized ?: SizedBindings(targets).also { sized = it },
            FrameBlocks(frame, targets),
        )
        batches.clear()
        for (draw in draws) gather(frame, draw)
        setup.blurs = blurs(frame, targets)
        uniforms.send()
        overlayLayers.update(overlays)

        setup.isLayered = frame.channel == null && frame.shading !in UNLAYERED && batches.any { it.isTransparent }
        setup.outlines = batches.any { it.selected }
        if (setup.outlines && outlineMaskIsOutdated(frame)) drawOutlineMask(encoder, targets)
        if (setup.glows) drawGlow(encoder, setup)
        drawPicture(encoder, frame, setup, picture)
    }

    private fun blurs(frame: Frame, targets: Targets): List<BlurBlocks> {
        val glows = frame.bloom && frame.channel == null && frame.shading in GLOWING && batches.any { it.material.glows }
        return if (glows) targets.bloom(gpu).levels.map(uniforms::blurBlocks) else emptyList()
    }

    private class Setup(val targets: Targets, val fixed: FixedBindings, val sized: SizedBindings, val blocks: FrameBlocks) {
        var isLayered = false

        /** For each size of the glow, or empty if nothing glows. */
        var blurs = emptyList<BlurBlocks>()
        val glows get() = blurs.isNotEmpty()
        var outlines = false
    }

    private fun drawPicture(encoder: GpuEncoder, frame: Frame, setup: Setup, picture: GpuView) {
        if (setup.isLayered) return drawLayeredPicture(encoder, frame, setup, picture)
        val samples = setup.targets.colour?.view
        // The glow is added to a finished picture, so what lies over the meshes waits for a pass after it.
        val into = if (setup.glows) setup.targets.behind(gpu).view else picture
        val spec = GpuPassSpec(
            "main",
            colour = samples ?: into,
            resolve = into.takeIf { samples != null },
            clear = frame.background.top,
            depth = setup.targets.depth.view,
            keepsDepth = setup.glows,
        )
        encoder.pass(spec) {
            cover(pipelines.backdrop, setup.fixed.backdrop, setup.blocks.backdrop)
            if (frame.shading != Shading.WIREFRAME) {
                drawBatches(if (frame.shading == Shading.XRAY) pipelines.xray else pipelines.mesh)
            }
            drawGrid(frame, setup)
            if (!setup.glows) drawEffects(setup)
        }
        if (!setup.glows) return
        val over = GpuPassSpec(
            "over",
            colour = samples ?: picture,
            resolve = picture.takeIf { samples != null },
            clear = frame.background.top,
            depth = setup.targets.depth.view,
            clearsDepth = false,
        )
        encoder.pass(over) {
            cover(pipelines.shine, setup.sized.glow(setup.targets).shine)
            drawEffects(setup)
        }
    }

    private fun GpuPass.drawGrid(frame: Frame, setup: Setup) {
        if (frame.shownGrid != null) cover(pipelines.grid, setup.fixed.grid, setup.blocks.grid)
    }

    /** What lies over the meshes. */
    private fun GpuPass.drawEffects(setup: Setup) {
        val blocks = setup.blocks
        if (setup.outlines) cover(pipelines.outline, setup.sized.outline, blocks.outline)
        overlayLayers.draw(this, setup.fixed.overlay, blocks.overlay, blocks.topOverlay)
    }

    /** First everything that hides what is behind it, then the transparent surfaces, and what lies over them last. */
    private fun drawLayeredPicture(encoder: GpuEncoder, frame: Frame, setup: Setup, picture: GpuView) {
        val layers = setup.targets.layers(gpu)
        val behind = setup.targets.behind(gpu).view
        val samples = setup.targets.colour?.view
        val opaque = GpuPassSpec(
            "opaque",
            colour = samples ?: behind,
            resolve = behind.takeIf { samples != null },
            clear = frame.background.top,
            keepsColour = true,
            depth = layers.opaque.view,
            keepsDepth = true,
        )
        encoder.pass(opaque) {
            cover(pipelines.backdrop, setup.fixed.backdrop, setup.blocks.backdrop)
            drawBatches(pipelines.mesh) { !it.isTransparent }
            drawBatches(pipelines.opaqueParts) { it.isTransparent }
            drawGrid(frame, setup)
        }
        val bound = setup.sized.layers(setup.targets)
        drawLayers(encoder, layers, bound)
        val main = GpuPassSpec(
            "main",
            colour = samples ?: picture,
            resolve = picture.takeIf { samples != null },
            depth = layers.opaque.view,
            clearsDepth = false,
        )
        encoder.pass(main) {
            if (setup.glows) {
                cover(pipelines.shineLayers, setup.sized.glow(setup.targets).shineLayers(layers))
            } else {
                cover(pipelines.through, bound.through)
            }
            drawBatches(pipelines.covers) { it.isTransparent }
            drawEffects(setup)
        }
    }

    private fun drawLayers(encoder: GpuEncoder, targets: LayerTargets, bound: LayerBindings) {
        val into = targets.samples ?: targets.light
        for (layer in 0 until LAYERS) {
            val depth = targets.depths[layer % 2].view
            val before = bound.before[layer % 2]
            encoder.pass(GpuPassSpec("layer depth", colour = null, depth = depth, keepsDepth = true)) {
                drawBatches(if (layer == 0) pipelines.firstLayer else pipelines.nextLayer, before) { it.isTransparent }
            }
            val clear = NOTHING.takeIf { layer == 0 }
            encoder.pass(GpuPassSpec("layer", into.view, clear = clear, depth = depth, clearsDepth = false, keepsDepth = true)) {
                drawBatches(pipelines.layer, before) { it.isTransparent }
            }
        }
        val resolve = targets.light.view.takeIf { targets.samples != null }
        encoder.pass(GpuPassSpec("rest", into.view, resolve)) {
            drawBatches(pipelines.rest, bound.before[LAYERS % 2]) { it.isTransparent }
        }
    }

    private fun targets(frame: Frame): Targets {
        val width = frame.width.coerceAtLeast(1)
        val height = frame.height.coerceAtLeast(1)
        targets?.takeIf { it.width == width && it.height == height }?.let { return it }
        sized?.close()
        sized = null
        targets?.close()
        outlineMaskKey.clear()
        return Targets(gpu, width, height).also { targets = it }
    }

    private fun startUniforms(draws: List<MeshDraw>) {
        var runs = 0
        for (draw in draws) runs += meshes[draw.mesh]?.runs?.size ?: 0
        if (!uniforms.start(FIXED_BLOCKS + runs)) return
        fixed?.close()
        fixed = null
        sized?.close()
        sized = null
        materials.clear()
    }

    private fun gather(frame: Frame, draw: MeshDraw) {
        val mesh = meshes[draw.mesh] ?: return
        for (run in mesh.runs) {
            val looks = draw.materials.getOrNull(run.material) ?: draw.materials.firstOrNull() ?: NO_MATERIAL
            val material = materials[looks]
            val batch = batches.add()
            batch.meshId = draw.mesh
            batch.mesh = mesh
            batch.material = material
            batch.firstIndex = run.firstIndex
            batch.indexCount = run.indexCount
            batch.hidesBacks = looks.hidesBacks
            batch.uniforms = uniforms.meshBlock(frame, material, draw.opacity)
            batch.selected = draw.selected
            batch.isTransparent = material.isTransparent || draw.opacity < 1f
        }
    }

    /**
     * The mask holds every selected mesh, drawn without a depth test. While the camera, the selection and the meshes
     * stay as they are, the one from the last frame still holds. Displacement moves vertices by a texture, so then it never does.
     */
    private fun outlineMaskIsOutdated(frame: Frame): Boolean {
        val key = spareKey
        key.clear()
        if (frame.displacement <= 0f) {
            key.add(meshes.version)
            for (value in frame.camera.viewProjection) key.add(value.toRawBits().toLong())
            batches.forEach {
                if (it.selected) {
                    key.add(it.meshId)
                    key.add(it.firstIndex.toLong())
                    key.add(it.indexCount.toLong())
                    key.add(if (it.hidesBacks) 1 else 0)
                }
            }
            if (key == outlineMaskKey) return false
        }
        spareKey = outlineMaskKey
        outlineMaskKey = key
        return true
    }

    private fun drawOutlineMask(encoder: GpuEncoder, targets: Targets) {
        outlineMasksDrawn++
        encoder.pass(GpuPassSpec("outline mask", targets.outlineMask.view, clear = NOTHING)) {
            drawBatches(pipelines.outlineMask) { it.selected }
        }
    }

    private fun drawGlow(encoder: GpuEncoder, setup: Setup) {
        val targets = setup.targets.bloom(gpu)
        val bound = setup.sized.glow(setup.targets)
        val levels = targets.levels
        val emitted = targets.samples.view
        encoder.pass(GpuPassSpec("emitted", emitted, levels[0].light.view, clear = NOTHING, depth = targets.depth.view)) {
            drawBatches(pipelines.emission) { !it.isTransparent }
            drawBatches(pipelines.emissionThrough) { it.isTransparent }
        }
        fun blur(label: String, into: GpuTexture, pipeline: GpuPipeline, bindings: GpuBindings, block: Int) =
            encoder.pass(GpuPassSpec(label, into.view, clear = NOTHING)) { cover(pipeline, bindings, block) }
        for (i in 1 until levels.size) blur("halve", levels[i].light, pipelines.halve, bound.lights[i - 1], setup.blurs[i].across)
        for (i in levels.indices.reversed()) {
            blur("blur across", levels[i].across, pipelines.blur, bound.lights[i], setup.blurs[i].across)
            blur("blur down", levels[i].light, pipelines.sum, bound.sums[i], setup.blurs[i].down)
        }
    }

    /** Draws over the whole picture. */
    private fun GpuPass.cover(pipeline: GpuPipeline, bindings: GpuBindings, uniforms: Int = GpuPass.NO_UNIFORMS) {
        pipeline(pipeline)
        bindings(bindings, uniforms)
        draw(3)
    }

    /** [layers] are the bindings beside the material's, for pipelines that use them. */
    private inline fun GpuPass.drawBatches(pipelines: Sided, layers: GpuBindings? = null, isDrawn: (Batch) -> Boolean = { true }) {
        var bound: MeshEntry? = null
        var set: GpuPipeline? = null
        for (i in 0 until batches.size) {
            val batch = batches.all[i]
            if (!isDrawn(batch)) continue
            val wanted = if (batch.hidesBacks) pipelines.front else pipelines.both
            if (wanted !== set) {
                set = wanted
                pipeline(wanted)
                layers?.let { bindings(it, group = 1) }
            }
            bindings(batch.material.bindings, batch.uniforms)
            if (batch.mesh !== bound) {
                bound = batch.mesh
                vertices(batch.mesh.vertices)
                indices(batch.mesh.indices)
            }
            drawIndexed(batch.indexCount, batch.firstIndex)
        }
    }

    override fun close() {
        fixed?.close()
        sized?.close()
        targets?.close()
        materials.clear()
        overlayLayers.close()
        spots.close()
        uniforms.close()
    }

    /** The uniforms every frame has. */
    private inner class FrameBlocks(frame: Frame, targets: Targets) {
        val backdrop = uniforms.block()

        init {
            uniforms.put(frame.background.top)
            uniforms.put(frame.background.bottom)
            uniforms.putGlow(frame.background.glow, targets.width, targets.height, frame.shownGrid != null)
            frame.shownGrid?.let { uniforms.putGround(frame.camera, it, spots.map) }
        }

        val grid = frame.shownGrid?.let { uniforms.gridBlock(frame.camera, it, spots.map) } ?: 0
        val outline = uniforms.block()

        init {
            uniforms.put(frame.outline)
            uniforms.put(1f / targets.width, 1f / targets.height, 0f, 0f)
        }

        val overlay = uniforms.overlayBlock(frame, OVERLAY_BIAS)
        val topOverlay = uniforms.overlayBlock(frame, TOP_OVERLAY_BIAS)
    }

    private inner class FixedBindings : AutoCloseable {
        private val buffer = checkNotNull(uniforms.buffer)
        val backdrop = gpu.bindings(
            pipelines.backdropLayout,
            GpuResource.Uniforms(buffer, Pipelines.BACKDROP_BYTES),
            clampedSampler,
            spots.view,
        )
        val grid = gpu.bindings(
            pipelines.gridLayout,
            GpuResource.Uniforms(buffer, Pipelines.GRID_BYTES),
            clampedSampler,
            spots.view,
        )
        val overlay = gpu.bindings(pipelines.overlayLayout, GpuResource.Uniforms(buffer, Pipelines.OVERLAY_BYTES))

        override fun close(): Unit = listOf(backdrop, grid, overlay).forEach { it.close() }
    }

    private inner class SizedBindings(targets: Targets) : AutoCloseable {
        private val buffer = checkNotNull(uniforms.buffer)
        val outline = gpu.bindings(
            pipelines.outlineLayout,
            GpuResource.Uniforms(buffer, Pipelines.OUTLINE_BYTES),
            clampedSampler,
            targets.outlineMask.view,
        )

        private var layered: LayerBindings? = null
        private var glowing: GlowBindings? = null

        fun layers(targets: Targets): LayerBindings =
            layered ?: LayerBindings(targets.layers(gpu), targets.behind(gpu)).also { layered = it }

        fun glow(targets: Targets): GlowBindings =
            glowing ?: GlowBindings(targets.bloom(gpu), targets.behind(gpu), buffer).also { glowing = it }

        override fun close() {
            outline.close()
            layered?.close()
            glowing?.close()
        }
    }

    private inner class GlowBindings(targets: BloomTargets, private val behind: GpuTexture, buffer: GpuBuffer) : AutoCloseable {
        private val block = GpuResource.Uniforms(buffer, Pipelines.BLUR_BYTES)
        private val light = targets.levels[0].light

        /** For each size, what reads its light. */
        val lights = targets.levels.map { blur(it.light, it.light) }

        /** For each size, what reads it after the blur across, together with the next smaller one. The smallest has none. */
        val sums = targets.levels.map { level -> blur(level.across, targets.levels.getOrNull(level.index + 1)?.light ?: level.across) }
        val shine = shine(behind)
        private var overLayers: GpuBindings? = null

        fun shineLayers(layers: LayerTargets): GpuBindings = overLayers ?: shine(layers.light).also { overLayers = it }

        private fun blur(texture: GpuTexture, smaller: GpuTexture) =
            gpu.bindings(pipelines.blurLayout, block, clampedSampler, texture.view, smaller.view)

        private fun shine(layers: GpuTexture) = gpu.bindings(pipelines.shineLayout, behind.view, layers.view, clampedSampler, light.view)

        override fun close() {
            (lights + sums + shine).forEach { it.close() }
            overLayers?.close()
        }
    }

    private inner class LayerBindings(targets: LayerTargets, behind: GpuTexture) : AutoCloseable {
        /** For a layer whose depth goes to the first or the second of [LayerTargets.depths]: the other one, and what is opaque. */
        val before = targets.depths.reversed().map { gpu.bindings(pipelines.layerLayout, it.view, targets.opaque.view) }
        val through = gpu.bindings(pipelines.throughLayout, behind.view, targets.light.view)

        override fun close(): Unit = (before + through).forEach { it.close() }
    }

    private companion object {
        const val FIXED_BLOCKS = 5 + 2 * BloomTargets.SIZES

        /** How many layers of transparent surfaces lie in the right order. What is behind them all shows without one. */
        const val LAYERS = 4

        /** How far overlays are drawn in front of the surface they lie on, as a part of the depth range. */
        const val OVERLAY_BIAS = 0.000045f
        const val TOP_OVERLAY_BIAS = 0.00012f
        val GLOWING = setOf(Shading.STUDIO, Shading.CLAY, Shading.SOLID)
        val UNLAYERED = setOf(Shading.WIREFRAME, Shading.XRAY)
        val NOTHING = FloatArray(4)
        val NO_MATERIAL = Material()
    }
}

private val Frame.shownGrid: Grid? get() = grid?.takeIf { it.lines[3] > 0f }

private fun Uniforms.meshBlock(frame: Frame, material: BoundMaterial, opacity: Float): Int {
    val offset = block()
    val camera = frame.camera
    put(camera.viewProjection)
    put(camera.viewDirection, if (camera.orthographic) 1f else 0f)
    put(camera.right, frame.shading.ordinal.toFloat())
    put(camera.up, frame.channel?.let { it.ordinal + 1f } ?: 0f)
    put(camera.position, opacity.coerceIn(0f, 1f))
    put(material.baseColour, material.surfaceFlag, material.emissionFlag, material.normal)
    put(material.columns, material.rows, material.lobes, (frame.displacement.coerceAtLeast(0f) * 10_000).roundToInt().coerceAtMost(65_535))
    return offset
}

private fun Uniforms.putGlow(glow: Glow?, width: Int, height: Int, hasGrid: Boolean) {
    if (glow == null) {
        repeat(2) { put(0f, 0f, 0f, 0f) }
        return
    }
    val x = glow.centre[0] * width
    val y = glow.centre[1] * height
    val farthest = hypot(maxOf(x, width - x), maxOf(y, height - y))
    put(glow.colour[0], glow.colour[1], glow.colour[2], 1f)
    put(x, y, 1f / (glow.reach * farthest), if (hasGrid) 1f else 0f)
}

private fun Uniforms.gridBlock(camera: Camera, grid: Grid, map: SpotMap): Int {
    val offset = block()
    put(camera.viewProjection)
    putGround(camera, grid, map)
    put(grid.lines)
    put(grid.axisX)
    put(grid.axisZ)
    return offset
}

private fun Uniforms.putGround(camera: Camera, grid: Grid, map: SpotMap) {
    val view = camera.viewDirection
    put(camera.position, if (camera.orthographic) 1f else 0f)
    put(-view[0], -view[1], -view[2], camera.distance)
    put(camera.right, grid.step.coerceAtLeast(1e-4f))
    put(camera.up, grid.fadeRadius.coerceAtLeast(1e-3f))
    put(grid.halfSize)
    put(grid.centre)
    if (grid.spots == null) put(0f, 0f, 0f, 0f) else put(map.left, map.top, map.texel, 1f)
}

private fun Uniforms.overlayBlock(frame: Frame, bias: Float): Int {
    val offset = block()
    put(frame.camera.viewProjection)
    put(frame.width.toFloat(), frame.height.toFloat(), bias, 0f)
    put(frame.camera.viewDirection, 0f)
    return offset
}

/** Where the uniforms of a size's two blurs start. */
private class BlurBlocks(val across: Int, val down: Int)

private fun Uniforms.blurBlocks(level: BloomLevel) =
    BlurBlocks(across = blurBlock(level, 1f / level.width, 0f), down = blurBlock(level, 0f, 1f / level.height))

private fun Uniforms.blurBlock(level: BloomLevel, stepX: Float, stepY: Float): Int {
    val offset = block()
    put(stepX, stepY, if (level.index + 1 < BloomTargets.SIZES) 1f else 0f, level.blur.taps.size / 2f)
    put(level.strength, level.blur.middle, 0f, 0f)
    put(level.blur.taps)
    return offset
}
