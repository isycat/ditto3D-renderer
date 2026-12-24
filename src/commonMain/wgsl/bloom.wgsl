struct EmissiveUniforms {
    view_proj: mat4x4<f32>,
    // x = has_emissive (2 when sampling gives linear light), y = udim_cols, z = udim_rows, w = 0
    flags: vec4<i32>,
}

@group(0) @binding(0) var<uniform> u_em: EmissiveUniforms;
@group(0) @binding(1) var u_em_sampler: sampler;
@group(0) @binding(2) var u_em_tex: texture_2d<f32>;

struct EmVsOut {
    @builtin(position) clip_pos: vec4<f32>,
    @location(0) uv: vec2<f32>,
}

@vertex
fn vs_emissive(@location(0) a_pos: vec3<f32>, @location(3) a_uv0: vec2<f32>) -> EmVsOut {
    var out: EmVsOut;
    out.uv = a_uv0;
    var clip = u_em.view_proj * vec4<f32>(a_pos, 1.0);
    clip.z = (clip.z + clip.w) * 0.5;
    out.clip_pos = clip;
    return out;
}

@fragment
fn fs_emissive(in: EmVsOut) -> @location(0) vec4<f32> {
    let grid_x = max(u_em.flags.y, 1);
    let grid_y = max(u_em.flags.z, 1);
    let multi_tile = grid_x > 1 || grid_y > 1;
    let grid_f = vec2<f32>(f32(grid_x), f32(grid_y));
    let tile = clamp(floor(in.uv), vec2<f32>(0.0), grid_f - vec2<f32>(1.0));
    let local_uv = clamp(in.uv - tile, vec2<f32>(0.0005), vec2<f32>(0.9995));
    let sample_uv = select(
        vec2<f32>(in.uv.x, 1.0 - in.uv.y),
        vec2<f32>((tile.x + local_uv.x) / grid_f.x, 1.0 - (tile.y + local_uv.y) / grid_f.y),
        multi_tile,
    );
    let c = textureSampleLevel(u_em_tex, u_em_sampler, sample_uv, 0.0).rgb;
    if (u_em.flags.x == 0) {
        return vec4<f32>(0.0, 0.0, 0.0, 1.0);
    }
    let lo = c / 12.92;
    let hi = pow((c + vec3<f32>(0.055)) / 1.055, vec3<f32>(2.4));
    let decoded = mix(lo, hi, step(vec3<f32>(0.04045), c));
    let lin = select(decoded, c, u_em.flags.x == 2);
    return vec4<f32>(lin, 1.0);
}

struct BlurUniforms {
    // xy = step, z = intensity, w = 0
    step_intensity: vec4<f32>,
}

@group(0) @binding(0) var<uniform> u_blur: BlurUniforms;
@group(0) @binding(1) var u_blur_sampler: sampler;
@group(0) @binding(2) var u_blur_tex: texture_2d<f32>;
@group(0) @binding(3) var u_glow_tex: texture_2d<f32>;

struct QuadVsOut {
    @builtin(position) clip_pos: vec4<f32>,
    @location(0) uv: vec2<f32>,
}

@vertex
fn vs_quad(@builtin(vertex_index) vid: u32) -> QuadVsOut {
    var pos = array<vec2<f32>, 3>(
        vec2<f32>(-1.0, -1.0),
        vec2<f32>(3.0, -1.0),
        vec2<f32>(-1.0, 3.0),
    );
    let p = pos[vid];
    var out: QuadVsOut;
    out.uv = vec2<f32>(p.x * 0.5 + 0.5, 0.5 - p.y * 0.5);
    out.clip_pos = vec4<f32>(p, 0.0, 1.0);
    return out;
}

@fragment
fn fs_blur(in: QuadVsOut) -> @location(0) vec4<f32> {
    let step_xy = u_blur.step_intensity.xy;
    var acc = textureSampleLevel(u_blur_tex, u_blur_sampler, in.uv, 0.0).rgb * 0.227027;
    acc += (textureSampleLevel(u_blur_tex, u_blur_sampler, in.uv + step_xy * 1.384615, 0.0).rgb
        + textureSampleLevel(u_blur_tex, u_blur_sampler, in.uv - step_xy * 1.384615, 0.0).rgb) * 0.316216;
    acc += (textureSampleLevel(u_blur_tex, u_blur_sampler, in.uv + step_xy * 3.230769, 0.0).rgb
        + textureSampleLevel(u_blur_tex, u_blur_sampler, in.uv - step_xy * 3.230769, 0.0).rgb) * 0.070270;
    return vec4<f32>(acc, 1.0);
}

@fragment
fn fs_comp(in: QuadVsOut) -> @location(0) vec4<f32> {
    // Only the halo around a glowing area. The area itself already shows the light its material emits.
    let blurred = textureSampleLevel(u_blur_tex, u_blur_sampler, in.uv, 0.0).rgb;
    let glow = textureSampleLevel(u_glow_tex, u_blur_sampler, in.uv, 0.0).rgb;
    let hdr = max(blurred - glow, vec3<f32>(0.0)) * u_blur.step_intensity.z;
    let c = hdr / (vec3<f32>(1.0) + hdr);
    let lo = c * 12.92;
    let hi = 1.055 * pow(c, vec3<f32>(1.0 / 2.4)) - vec3<f32>(0.055);
    let srgb = mix(lo, hi, step(vec3<f32>(0.0031308), c));
    return vec4<f32>(srgb, 1.0);
}
