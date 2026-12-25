struct BackdropUniforms {
    top_color: vec4<f32>,
    bottom_color: vec4<f32>,
    // The light's colour, and 1 where there is one.
    glow: vec4<f32>,
    // Its middle in pixels, and 1 divided by its radius.
    glow_shape: vec4<f32>,
}

@group(0) @binding(0)
var<uniform> u_backdrop: BackdropUniforms;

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

@fragment
fn fs_main(in: VsOut) -> @location(0) vec4<f32> {
    let t = clamp(in.uv.y, 0.0, 1.0);
    let rgb = mix(u_backdrop.top_color.rgb, u_backdrop.bottom_color.rgb, t);
    let away = distance(in.clip_pos.xy, u_backdrop.glow_shape.xy) * u_backdrop.glow_shape.z;
    let light = u_backdrop.glow.a * clamp(1.0 - away, 0.0, 1.0);
    // Less than one step of an 8-bit colour, so that the fade has no visible rings.
    let noise = fract(52.9829189 * fract(dot(in.clip_pos.xy, vec2<f32>(0.06711056, 0.00583715)))) - 0.5;
    let grain = noise / 255.0 * ceil(light);
    return vec4<f32>(mix(rgb, u_backdrop.glow.rgb, light) + grain, 1.0);
}
