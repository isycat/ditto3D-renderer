// Draws a texture's level from the next larger one: each texel is the mean of the 2x2 texels it covers.
// Colour textures are read and written through sRGB views, so their mean is one of light.

@group(0) @binding(0) var u_larger: texture_2d<f32>;

@vertex
fn vs_main(@builtin(vertex_index) vid: u32) -> @builtin(position) vec4<f32> {
    let corner = vec2<f32>(f32((vid << 1u) & 2u), f32(vid & 2u));
    return vec4<f32>(corner * 2.0 - 1.0, 0.0, 1.0);
}

@fragment
fn fs_main(@builtin(position) pos: vec4<f32>) -> @location(0) vec4<f32> {
    let last = vec2<i32>(textureDimensions(u_larger)) - 1;
    let a = min(vec2<i32>(pos.xy) * 2, last);
    let b = min(a + 1, last);
    return (textureLoad(u_larger, a, 0) + textureLoad(u_larger, vec2<i32>(b.x, a.y), 0)
        + textureLoad(u_larger, vec2<i32>(a.x, b.y), 0) + textureLoad(u_larger, b, 0)) * 0.25;
}
