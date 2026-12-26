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

// The light of the glowing area itself, without its rim of one texel. The texels are larger than the pixels of the picture, so
// near a rim, and all along a thin line, they also cover pixels that don't glow.
fn glow_within(uv: vec2<f32>) -> vec3<f32> {
    let texel = 1.0 / vec2<f32>(textureDimensions(u_glow_tex));
    var least = textureSampleLevel(u_glow_tex, u_blur_sampler, uv, 0.0).rgb;
    for (var i = 0; i < 4; i++) {
        let side = f32((i & 1) * 2 - 1);
        let offset = select(vec2<f32>(0.0, side), vec2<f32>(side, 0.0), i < 2) * texel;
        least = min(least, textureSampleLevel(u_glow_tex, u_blur_sampler, uv + offset, 0.0).rgb);
    }
    return least;
}

@fragment
fn fs_comp(in: QuadVsOut) -> @location(0) vec4<f32> {
    // Only the halo around a glowing area. The area itself already shows the light its material emits.
    let blurred = textureSampleLevel(u_blur_tex, u_blur_sampler, in.uv, 0.0).rgb;
    let glow = glow_within(in.uv);
    let hdr = max(blurred - glow, vec3<f32>(0.0)) * u_blur.step_intensity.z;
    let c = hdr / (vec3<f32>(1.0) + hdr);
    let lo = c * 12.92;
    let hi = 1.055 * pow(c, vec3<f32>(1.0 / 2.4)) - vec3<f32>(0.055);
    let srgb = mix(lo, hi, step(vec3<f32>(0.0031308), c));
    return vec4<f32>(srgb, 1.0);
}
