// Puts the layers of transparent surfaces before the picture of everything behind them. Light is mixed as light, as
// OpenPBR does with a surface's opacity, and not as the numbers of the screen's colours.

@group(0) @binding(0) var u_behind: texture_2d<f32>;
@group(0) @binding(1) var u_layers: texture_2d<f32>;

@vertex
fn vs_cover(@builtin(vertex_index) vid: u32) -> @builtin(position) vec4<f32> {
    let x = f32(vid & 1u) * 4.0 - 1.0;
    let y = f32(vid >> 1u) * 4.0 - 1.0;
    return vec4<f32>(x, y, 0.0, 1.0);
}

fn to_light(c: vec3<f32>) -> vec3<f32> {
    return select(c / 12.92, pow((c + vec3<f32>(0.055)) / 1.055, vec3<f32>(2.4)), c > vec3<f32>(0.04045));
}

fn to_screen(c: vec3<f32>) -> vec3<f32> {
    return select(c * 12.92, 1.055 * pow(max(c, vec3<f32>(1e-6)), vec3<f32>(1.0 / 2.4)) - vec3<f32>(0.055), c > vec3<f32>(0.0031308));
}

fn mixed(pixel: vec2<i32>, layers: vec4<f32>) -> vec4<f32> {
    let behind = textureLoad(u_behind, pixel, 0);
    if (layers.a <= 0.0) {
        return behind;
    }
    return vec4<f32>(clamp(to_screen(to_light(behind.rgb) * (1.0 - layers.a) + layers.rgb), vec3<f32>(0.0), vec3<f32>(1.0)), 1.0);
}

@fragment
fn fs_whole(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let pixel = vec2<i32>(pos.xy);
    return mixed(pixel, textureLoad(u_layers, pixel, 0));
}

// The picture is already there with all its samples, so only what changes is drawn.
@fragment
fn fs_changed(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let pixel = vec2<i32>(pos.xy);
    let layers = textureLoad(u_layers, pixel, 0);
    if (layers.a <= 0.0) {
        discard;
    }
    return mixed(pixel, layers);
}
