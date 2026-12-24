package com.isycat.ditto3d.renderer

/** Everything about a picture but the things in it. Colours are red, green, blue and alpha from 0 to 1. */
public class Frame(
    public val width: Int,
    public val height: Int,
    public val camera: Camera,
    public val background: Background,
    /** The ground grid, or null for none. */
    public val grid: Grid? = null,
    /** The colour of the line around selected meshes. */
    public val outline: FloatArray = floatArrayOf(1f, 1f, 1f, 1f),
    public val shading: Shading = Shading.STUDIO,
    /** The one channel of the materials to show, or null for the lit surface. */
    public val channel: Channel? = null,
    /** Whether glowing surfaces shine onto what is around them. */
    public val bloom: Boolean = false,
    /** How far, in world units, a material's height moves the surface. 0 only shades it. */
    public val displacement: Float = 0f,
)

public class Camera(
    /** World to clip space, column by column, with a depth from -1 to 1. */
    public val viewProjection: FloatArray,
    public val position: FloatArray,
    /** From what is looked at to the camera. */
    public val viewDirection: FloatArray,
    public val right: FloatArray,
    public val up: FloatArray,
    /** How far away what is looked at is. */
    public val distance: Float,
    public val orthographic: Boolean = false,
)

public class Background(public val top: FloatArray, public val bottom: FloatArray)

/** A grid on the ground, which is the plane through the origin that Y stands on. */
public class Grid(
    /** The world units between its finest lines. */
    public val step: Float,
    public val fadeRadius: Float,
    /** Half its size along X and Z. */
    public val halfSize: FloatArray,
    /** Its middle along X and Z. */
    public val centre: FloatArray,
    public val lines: FloatArray,
    public val axisX: FloatArray,
    public val axisZ: FloatArray,
)

/** How meshes are lit. The order is the shader's. */
public enum class Shading {
    STUDIO,
    MATCAP,

    /** Meshes are not drawn. The app draws their edges as [Overlays]. */
    WIREFRAME,
    XRAY,
    CLAY,
    SOLID,
}

/** A channel of a material that can be shown by itself. The order is the shader's. */
public enum class Channel { BASE_COLOUR, NORMAL, ROUGHNESS, METALLIC, OCCLUSION, EMISSION, HEIGHT, OPACITY }

/** One mesh in a frame. */
public class MeshDraw(
    /** The id it was given in [Renderer.updateMesh]. */
    public val mesh: Long,
    /** What its material runs are drawn with. A run beyond the last material uses the first. */
    public val materials: List<Material> = listOf(Material()),
    public val selected: Boolean = false,
    public val opacity: Float = 1f,
)

/** The textures of a surface, by the ids they were given in [Renderer.setTexture]. 0 is no texture. */
public data class Material(
    val baseColour: Long = 0,
    /** Occlusion, roughness, metallic and height, in red, green, blue and alpha. */
    val surface: Long = 0,
    val emission: Long = 0,
    val normal: Long = 0,
    /** Coat, coat roughness, fuzz and subsurface, in red, green, blue and alpha. */
    val lobes: Long = 0,
    /** How many UDIM tiles the textures hold side by side. */
    val columns: Int = 1,
    val rows: Int = 1,
)
