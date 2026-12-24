struct BackdropUniforms {
    top_color: vec4<f32>,
    bottom_color: vec4<f32>,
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
    return vec4<f32>(rgb, 1.0);
}
