struct OutlineCompUniforms {
    outline_color: vec4<f32>,
    texel_size: vec4<f32>,
}

@group(0) @binding(0) var<uniform> u_comp: OutlineCompUniforms;
@group(0) @binding(1) var u_mask_sampler: sampler;
@group(0) @binding(2) var u_mask_tex: texture_2d<f32>;

struct CompVsOut {
    @builtin(position) clip_pos: vec4<f32>,
    @location(0) uv: vec2<f32>,
}

@vertex
fn vs_comp(@builtin(vertex_index) vid: u32) -> CompVsOut {
    var pos = array<vec2<f32>, 3>(
        vec2<f32>(-1.0, -1.0),
        vec2<f32>(3.0, -1.0),
        vec2<f32>(-1.0, 3.0),
    );
    let p = pos[vid];
    var out: CompVsOut;
    out.uv = vec2<f32>(p.x * 0.5 + 0.5, 0.5 - p.y * 0.5);
    out.clip_pos = vec4<f32>(p, 0.0, 1.0);
    return out;
}

fn diag4(uv: vec2<f32>, radius: f32) -> f32 {
    let d = u_comp.texel_size.xy * radius;
    let a = max(
        textureSampleLevel(u_mask_tex, u_mask_sampler, uv + d, 0.0).r,
        textureSampleLevel(u_mask_tex, u_mask_sampler, uv - d, 0.0).r,
    );
    let b = max(
        textureSampleLevel(u_mask_tex, u_mask_sampler, uv + vec2<f32>(d.x, -d.y), 0.0).r,
        textureSampleLevel(u_mask_tex, u_mask_sampler, uv + vec2<f32>(-d.x, d.y), 0.0).r,
    );
    return max(a, b);
}

@fragment
fn fs_comp(in: CompVsOut) -> @location(0) vec4<f32> {
    let center = textureSampleLevel(u_mask_tex, u_mask_sampler, in.uv, 0.0).r;
    if (center > 0.5) {
        discard;
    }
    if (diag4(in.uv, 0.75) > 0.20) {
        return vec4<f32>(u_comp.outline_color.rgb, 0.95);
    }
    if (diag4(in.uv, 1.65) <= 0.10) {
        discard;
    }
    return vec4<f32>(u_comp.outline_color.rgb, 0.45);
}
