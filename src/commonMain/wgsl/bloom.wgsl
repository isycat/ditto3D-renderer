// Spreads the light of glowing surfaces, as a lens does. The light is halved in size several times, each size is blurred
// across and then down, and from the smallest on each is added to the next larger one. So the sum has a bright, narrow
// middle and wide, faint surroundings.

struct BlurUniforms {
    // The way to the next texel, the share of the smaller size that is added, and the number of taps on each side.
    step_smaller_taps: vec4<f32>,
    // How strong this size is, and the weight of the middle.
    strength_middle: vec4<f32>,
    // Two taps in each: how far away in texels, and how heavy.
    taps: array<vec4<f32>, 8>,
}

@group(0) @binding(0) var<uniform> u_blur: BlurUniforms;
@group(0) @binding(1) var u_blur_sampler: sampler;
@group(0) @binding(2) var u_blur_tex: texture_2d<f32>;
@group(0) @binding(3) var u_smaller_tex: texture_2d<f32>;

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

// Outside the picture it is dark, or a glow at its edge would count again for everything beyond.
fn light_at(uv: vec2<f32>) -> vec3<f32> {
    let size = vec2<f32>(textureDimensions(u_blur_tex));
    let inside = clamp(min(uv, vec2<f32>(1.0) - uv) * size + vec2<f32>(0.5), vec2<f32>(0.0), vec2<f32>(1.0));
    return textureSampleLevel(u_blur_tex, u_blur_sampler, uv, 0.0).rgb * (inside.x * inside.y);
}

// The mean of 4 by 4 texels, so that small bright spots don't flicker as they move.
@fragment
fn fs_halve(in: QuadVsOut) -> @location(0) vec4<f32> {
    let texel = 1.0 / vec2<f32>(textureDimensions(u_blur_tex));
    let sum = light_at(in.uv + texel * vec2<f32>(-1.0, -1.0)) + light_at(in.uv + texel * vec2<f32>(1.0, -1.0))
        + light_at(in.uv + texel * vec2<f32>(-1.0, 1.0)) + light_at(in.uv + texel * vec2<f32>(1.0, 1.0));
    return vec4<f32>(sum * 0.25, 1.0);
}

fn blurred(uv: vec2<f32>) -> vec3<f32> {
    let step_xy = u_blur.step_smaller_taps.xy;
    var sum = light_at(uv) * u_blur.strength_middle.y;
    for (var i = 0; i < i32(u_blur.step_smaller_taps.w); i++) {
        let two = u_blur.taps[i / 2];
        let tap = select(two.zw, two.xy, i % 2 == 0);
        sum += (light_at(uv + step_xy * tap.x) + light_at(uv - step_xy * tap.x)) * tap.y;
    }
    return sum;
}

@fragment
fn fs_blur(in: QuadVsOut) -> @location(0) vec4<f32> {
    return vec4<f32>(blurred(in.uv), 1.0);
}

@fragment
fn fs_sum(in: QuadVsOut) -> @location(0) vec4<f32> {
    let smaller = textureSampleLevel(u_smaller_tex, u_blur_sampler, in.uv, 0.0).rgb * u_blur.step_smaller_taps.z;
    return vec4<f32>(blurred(in.uv) * u_blur.strength_middle.x + smaller, 1.0);
}
