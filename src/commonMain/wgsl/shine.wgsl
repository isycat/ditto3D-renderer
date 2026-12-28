// Adds the light around glowing surfaces to the picture. It comes after `through.wgsl` and uses its functions.
//
// Light adds up before it is fitted to what a screen can show, so this takes the picture's colours back to light, adds the
// glow and fits the sum again. A pixel without any glow stays as it is.

@group(0) @binding(2) var u_shine_sampler: sampler;
@group(0) @binding(3) var u_shine: texture_2d<f32>;

// The part of `pbr_neutral_tone_map` in `mesh.wgsl` that fits bright light to the screen, and its opposite.
const COMPRESSED_FROM: f32 = 0.76;
const DESATURATION: f32 = 0.15;

fn compress(light: vec3<f32>) -> vec3<f32> {
    let peak = max(light.r, max(light.g, light.b));
    if (peak < COMPRESSED_FROM) {
        return light;
    }
    let d = 1.0 - COMPRESSED_FROM;
    let shown = 1.0 - d * d / (peak + d - COMPRESSED_FROM);
    let white = 1.0 - 1.0 / (DESATURATION * (peak - shown) + 1.0);
    return mix(light * (shown / peak), vec3<f32>(shown), white);
}

fn expand(shown_light: vec3<f32>) -> vec3<f32> {
    // The brightest number of the screen stands for everything above it, so it has no opposite of its own.
    let shown = min(max(shown_light.r, max(shown_light.g, shown_light.b)), 0.998);
    if (shown < COMPRESSED_FROM) {
        return shown_light;
    }
    let d = 1.0 - COMPRESSED_FROM;
    let peak = d * d / (1.0 - shown) - d + COMPRESSED_FROM;
    let undo_white = DESATURATION * (peak - shown) + 1.0;
    let coloured = (shown_light - vec3<f32>(shown)) * undo_white + vec3<f32>(shown);
    return coloured * (peak / shown);
}

fn shone(pos: vec4<f32>, picture: vec4<f32>) -> vec4<f32> {
    let uv = pos.xy / vec2<f32>(textureDimensions(u_behind));
    let shine = textureSampleLevel(u_shine, u_shine_sampler, uv, 0.0).rgb;
    if (max(shine.r, max(shine.g, shine.b)) < 1e-5) {
        return picture;
    }
    let sum = to_screen(compress(expand(to_light(picture.rgb)) + shine));
    // Less than one step of an 8-bit colour, so that the fade has no visible rings.
    let noise = fract(52.9829189 * fract(dot(pos.xy, vec2<f32>(0.06711056, 0.00583715)))) - 0.5;
    return vec4<f32>(clamp(sum + noise / 255.0, vec3<f32>(0.0), vec3<f32>(1.0)), 1.0);
}

@fragment
fn fs_shine(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    return shone(pos, textureLoad(u_behind, vec2<i32>(pos.xy), 0));
}

@fragment
fn fs_shine_layers(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let pixel = vec2<i32>(pos.xy);
    return shone(pos, mixed(pixel, textureLoad(u_layers, pixel, 0)));
}
