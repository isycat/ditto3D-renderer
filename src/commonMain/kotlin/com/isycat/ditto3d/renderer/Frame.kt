package com.isycat.ditto3d.renderer

/** Everything about a picture but the things in it. Colours are red, green, blue and alpha from 0 to 1. */
public class Frame(
    public val width: Int,
    public val height: Int,
    public val camera: Camera,
    public val background: Background,
    /** The ground grid, or null for none. The [Glow] of the [background] makes room for it. */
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

public class Background(
    public val top: FloatArray,
    public val bottom: FloatArray,
    /** A soft light behind everything, or null for none. */
    public val glow: Glow? = null,
)

/** A round light that fades evenly from its middle to its edge. */
public class Glow(
    public val colour: FloatArray,
    /** Its middle, as shares of the picture's width and height from the top left. */
    public val centre: FloatArray,
    /** Its radius, as a share of the way from its middle to the picture's farthest corner. */
    public val reach: Float,
)

/** A grid on the ground, which is the plane through the origin that Y stands on. */
public class Grid(
    /** The world units between its finest lines. */
    public val step: Float,
    /** How far it reaches from [centre], fading on the way. Not used with [spots], which keep their own size. */
    public val fadeRadius: Float,
    /** Half of what the camera sees at a distance of 1, across and up. */
    public val halfSize: FloatArray,
    /** Its middle along X and Z. */
    public val centre: FloatArray,
    /** The alpha is how strong every fifth line is. Those between are fainter, unless it is 1. At 0 there is no grid. */
    public val lines: FloatArray,
    public val axisX: FloatArray,
    public val axisZ: FloatArray,
    /** Where it shows, or null for all around [centre]. */
    public val spots: GridSpots? = null,
)

/**
 * Round spots on the ground, the only places where a [Grid] shows. It is whole in the inner half of a spot and fades
 * towards the edge. Spots that lie close to each other become one. The camera has no say in how large they are.
 *
 * The renderer works out their picture once and keeps it for as long as the circles stay the same, wherever the camera
 * goes. Give it the same array again to spare it the comparison, and a new one after a change.
 */
public class GridSpots(
    /** Three numbers for each spot: its middle along X and Z, and its radius. */
    public val circles: FloatArray,
) {
    init {
        require(circles.isNotEmpty() && circles.size % SpotMap.SPOT == 0) { "${circles.size} numbers are not whole spots" }
    }
}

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
    /** Whether the alpha of [emission] tells how bright it is: its colour as it is at 1, up to 16 times that at 0. */
    val emissionStrength: Boolean = false,
    /** Whether faces are left out where they are seen from behind. [Shading.XRAY] still shows them. */
    val hidesBacks: Boolean = false,
)
