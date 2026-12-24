struct OverlayUniforms {
    view_proj: mat4x4<f32>,
    // xy = viewport_size, z = depth_bias, w = 0
    viewport_bias: vec4<f32>,
    camera_view_dir: vec4<f32>,
}

@group(0) @binding(0) var<uniform> u_ov: OverlayUniforms;

struct LineVsOut {
    @builtin(position) clip_pos: vec4<f32>,
    @location(0) color: vec4<f32>,
}

@vertex
fn vs_line(@location(0) a_pos: vec3<f32>, @location(1) a_color: vec4<f32>) -> LineVsOut {
    var out: LineVsOut;
    out.color = a_color;
    var clip = u_ov.view_proj * vec4<f32>(a_pos, 1.0);
    clip.z = (clip.z + clip.w) * 0.5 - u_ov.viewport_bias.z * clip.w;
    out.clip_pos = clip;
    return out;
}

@fragment
fn fs_line(in: LineVsOut) -> @location(0) vec4<f32> {
    return in.color;
}

struct PointVsOut {
    @builtin(position) clip_pos: vec4<f32>,
    @location(0) corner: vec2<f32>,
    @location(1) color: vec4<f32>,
}

@vertex
fn vs_point(
    @location(0) a_pos: vec3<f32>,
    @location(1) a_corner: vec2<f32>,
    @location(2) a_color: vec4<f32>,
    @location(3) a_size: f32,
) -> PointVsOut {
    var out: PointVsOut;
    out.corner = a_corner;
    out.color = a_color;
    var clip = u_ov.view_proj * vec4<f32>(a_pos, 1.0);
    clip.z = (clip.z + clip.w) * 0.5 - 0.00004 * clip.w;
    let px_to_ndc = vec2<f32>(2.0) / max(u_ov.viewport_bias.xy, vec2<f32>(1.0));
    clip.x += a_corner.x * (a_size * 0.5) * px_to_ndc.x * clip.w;
    clip.y += a_corner.y * (a_size * 0.5) * px_to_ndc.y * clip.w;
    out.clip_pos = clip;
    return out;
}

@fragment
fn fs_point(in: PointVsOut) -> @location(0) vec4<f32> {
    let r = length(in.corner);
    if (r > 1.0) {
        discard;
    }
    let edge = smoothstep(1.0, 0.68, r);
    let border = smoothstep(0.60, 0.88, r);
    let rgb = mix(in.color.rgb, in.color.rgb * 0.25, border * 0.65);
    return vec4<f32>(rgb, in.color.a * edge);
}

struct SymVsOut {
    @builtin(position) clip_pos: vec4<f32>,
    @location(0) normal: vec3<f32>,
    @location(1) plane_uv: vec2<f32>,
    @location(2) color: vec4<f32>,
}

@vertex
fn vs_sym(
    @location(0) a_pos: vec3<f32>,
    @location(1) a_normal: vec3<f32>,
    @location(2) a_plane_uv: vec2<f32>,
    @location(3) a_color: vec4<f32>,
) -> SymVsOut {
    var out: SymVsOut;
    out.normal = a_normal;
    out.plane_uv = a_plane_uv;
    out.color = a_color;
    var clip = u_ov.view_proj * vec4<f32>(a_pos, 1.0);
    clip.z = (clip.z + clip.w) * 0.5;
    out.clip_pos = clip;
    return out;
}

@fragment
fn fs_sym(in: SymVsOut) -> @location(0) vec4<f32> {
    let r = length(in.plane_uv);
    let edge_fade = smoothstep(1.0, 0.28, r);
    if (edge_fade < 0.004) {
        discard;
    }
    let ndv = abs(dot(normalize(in.normal), normalize(u_ov.camera_view_dir.xyz)));
    let fresnel = pow(1.0 - clamp(ndv, 0.0, 1.0), 2.1);
    let band_a = smoothstep(0.62, 0.96, sin((in.plane_uv.x * 2.2 + in.plane_uv.y * 1.7) * 3.14159) * 0.5 + 0.5);
    let band_b = smoothstep(0.84, 0.99, sin((in.plane_uv.x * 4.8 + in.plane_uv.y * 3.6 + 0.7) * 3.14159) * 0.5 + 0.5);
    let sheen = band_a * 0.18 + band_b * 0.20;
    let spine = exp(-min(abs(in.plane_uv.x), abs(in.plane_uv.y)) * 22.0) * 0.12;
    let mirror_tint = mix(in.color.rgb, vec3<f32>(0.90, 0.95, 1.0), clamp(fresnel * 0.55 + sheen * 0.95, 0.0, 0.85));
    let alpha = (in.color.a + fresnel * 0.14 + sheen * 0.18 + spine) * edge_fade;
    return vec4<f32>(mirror_tint, clamp(alpha, 0.0, 0.55));
}
