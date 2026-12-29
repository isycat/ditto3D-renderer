struct BackdropUniforms {
    top_color: vec4<f32>,
    bottom_color: vec4<f32>,
    // The light's colour, and 1 where there is one.
    glow: vec4<f32>,
    // Its middle in pixels, 1 divided by its radius, and 1 where there is a grid to make room for.
    glow_shape: vec4<f32>,
    ground: Ground,
}

@group(0) @binding(0)
var<uniform> u_backdrop: BackdropUniforms;
@group(0) @binding(1) var u_spots_sampler: sampler;
@group(0) @binding(2) var u_spots: texture_2d<f32>;

// How far the mean reaches up and down, where the picture is 2 high, and how many places it takes each way.
const ROOM_EDGE: f32 = 0.24;
const ROOM_STEPS: i32 = 5;

struct VsOut {
    @builtin(position) clip_pos: vec4<f32>,
    @location(0) uv: vec2<f32>,
}

@vertex
fn vs_main(@builtin(vertex_index) vid: u32) -> VsOut {
    var pos = array<vec2<f32>, 3>(
        vec2<f32>(-1.0, -1.0),
        vec2<f32>(3.0, -1.0),
        vec2<f32>(-1.0, 3.0),
    );
    let p = pos[vid];
    var out: VsOut;
    // NDC y = +1 is top (t = 0), NDC y = -1 is bottom (t = 1).
    out.uv = vec2<f32>(p.x * 0.5 + 0.5, 0.5 - p.y * 0.5);
    out.clip_pos = vec4<f32>(p, 0.9999, 1.0);
    return out;
}

fn grid_at(ndc: vec2<f32>) -> f32 {
    let sight = sight_of(u_backdrop.ground, ndc);
    let t = way_to_ground(sight);
    if (t <= 0.0) {
        return 0.0;
    }
    return grid_strength(u_backdrop.ground, (sight.start + sight.direction * t).xz, u_spots, u_spots_sampler);
}

// The light makes room for the grid, or its faint lines and the light together look like haze. Seen from low down, the
// far edge of the grid is a thin line, so the mean of what is above and below keeps the light's edge soft.
fn room_for_grid(uv: vec2<f32>) -> f32 {
    let ndc = vec2<f32>(uv.x * 2.0 - 1.0, 1.0 - uv.y * 2.0);
    var sum = 0.0;
    for (var i = -ROOM_STEPS; i <= ROOM_STEPS; i++) {
        let weight = f32(ROOM_STEPS + 1 - abs(i));
        sum += weight * grid_at(ndc + vec2<f32>(0.0, f32(i) * ROOM_EDGE / f32(ROOM_STEPS + 1)));
    }
    return sum / f32((ROOM_STEPS + 1) * (ROOM_STEPS + 1));
}

@fragment
fn fs_main(in: VsOut) -> @location(0) vec4<f32> {
    let t = clamp(in.uv.y, 0.0, 1.0);
    let rgb = mix(u_backdrop.top_color.rgb, u_backdrop.bottom_color.rgb, t);
    let away = distance(in.clip_pos.xy, u_backdrop.glow_shape.xy) * u_backdrop.glow_shape.z;
    var light = u_backdrop.glow.a * clamp(1.0 - away, 0.0, 1.0);
    if (light > 0.0 && u_backdrop.glow_shape.w > 0.5) {
        light *= 1.0 - room_for_grid(in.uv);
    }
    // Less than one step of an 8-bit colour, so that the fade has no visible rings.
    let noise = fract(52.9829189 * fract(dot(in.clip_pos.xy, vec2<f32>(0.06711056, 0.00583715)))) - 0.5;
    let grain = noise / 255.0 * ceil(light);
    return vec4<f32>(mix(rgb, u_backdrop.glow.rgb, light) + grain, 1.0);
}
