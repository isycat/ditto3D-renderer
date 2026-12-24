struct GridUniforms {
    view_proj: mat4x4<f32>,
    eye_ortho: vec4<f32>,
    fwd_distance: vec4<f32>,
    right_minor_step: vec4<f32>,
    up_fade_radius: vec4<f32>,
    // xy = half_size, zw = center_xz
    half_size_center_xz: vec4<f32>,
    line_color: vec4<f32>,
    axis_x_color: vec4<f32>,
    axis_z_color: vec4<f32>,
}

@group(0) @binding(0) var<uniform> u_grid: GridUniforms;

struct VsOut {
    @builtin(position) clip_pos: vec4<f32>,
    @location(0) ndc: vec2<f32>,
}

struct FsOut {
    @location(0) color: vec4<f32>,
    @builtin(frag_depth) depth: f32,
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
    out.ndc = p;
    out.clip_pos = vec4<f32>(p, 0.0, 1.0);
    return out;
}

fn grid_ring_alpha(pos: vec2<f32>, fw: vec2<f32>, step_size: f32, ring_fade: f32) -> f32 {
    let max_fw = max(fw.x, fw.y);
    let aa = clamp(1.0 - (max_fw / step_size - 0.14) / 0.36, 0.0, 1.0);
    if (aa <= 0.001) {
        return 0.0;
    }
    let major_step = step_size * 5.0;
    let minor_dist = abs(fract(pos / step_size + vec2<f32>(0.5)) - vec2<f32>(0.5)) * step_size;
    let major_dist = abs(fract(pos / major_step + vec2<f32>(0.5)) - vec2<f32>(0.5)) * major_step;
    let cov_minor = clamp(max(1.0 - minor_dist.x / (fw.x * 1.15), 1.0 - minor_dist.y / (fw.y * 1.15)), 0.0, 1.0);
    let cov_major = clamp(max(1.0 - major_dist.x / (fw.x * 1.35), 1.0 - major_dist.y / (fw.y * 1.35)), 0.0, 1.0);
    return max(cov_minor * 0.16 * aa * ring_fade, cov_major * 0.32 * aa * ring_fade);
}

@fragment
fn fs_main(in: VsOut) -> FsOut {
    let ortho = u_grid.eye_ortho.w > 0.5;
    let eye = u_grid.eye_ortho.xyz;
    let fwd = u_grid.fwd_distance.xyz;
    let dist = u_grid.fwd_distance.w;
    let right = u_grid.right_minor_step.xyz;
    let minor_step = u_grid.right_minor_step.w;
    let up = u_grid.up_fade_radius.xyz;
    let fade_radius = u_grid.up_fade_radius.w;
    let half_size = u_grid.half_size_center_xz.xy;
    let center_xz = u_grid.half_size_center_xz.zw;

    let s = in.ndc * half_size;
    let ro = select(eye, eye + right * (s.x * dist) + up * (s.y * dist), ortho);
    let rd = select(fwd + right * s.x + up * s.y, fwd, ortho);
    let safe_rdy = select(rd.y, 1.0, abs(rd.y) < 1e-5);
    let t = -ro.y / safe_rdy;
    let world_pos = ro + rd * max(t, 0.0);
    let fw = max(fwidth(world_pos.xz), vec2<f32>(1e-5));

    if (abs(rd.y) < 1e-5 || t <= 0.0) {
        discard;
    }

    let clip = u_grid.view_proj * vec4<f32>(world_pos, 1.0);
    if (clip.w <= 1e-4) {
        discard;
    }
    let ndc_z = clip.z / clip.w;
    let depth = clamp(ndc_z * 0.5 + 0.5, 0.0, 1.0);

    let d_xz = world_pos.xz - center_xz;
    let dist_sq = dot(d_xz, d_xz);
    let r0 = max(fade_radius, 1.0);
    let r1 = r0 * 5.0;
    let r2 = r0 * 25.0;
    let f0 = exp(-dist_sq / (r0 * r0));
    let f1 = exp(-dist_sq / (r1 * r1));
    let f2 = exp(-dist_sq / (r2 * r2));
    if (f2 < 0.01) {
        discard;
    }

    let a0 = grid_ring_alpha(world_pos.xz, fw, minor_step, f0);
    let a1 = grid_ring_alpha(world_pos.xz, fw, minor_step * 5.0, f1);
    let a2 = grid_ring_alpha(world_pos.xz, fw, minor_step * 25.0, f2);
    var alpha = max(a0, max(a1, a2));
    var col = u_grid.line_color.rgb;

    let cov_x = clamp(1.0 - abs(world_pos.z) / (fw.y * 1.55), 0.0, 1.0);
    let cov_z = clamp(1.0 - abs(world_pos.x) / (fw.x * 1.55), 0.0, 1.0);
    let a_x = cov_x * 0.85 * f2;
    let a_z = cov_z * 0.85 * f2;
    if (a_x > alpha) {
        col = u_grid.axis_x_color.rgb;
        alpha = a_x;
    }
    if (a_z > alpha) {
        col = u_grid.axis_z_color.rgb;
        alpha = a_z;
    }
    if (alpha < 0.01) {
        discard;
    }

    var out: FsOut;
    out.color = vec4<f32>(col, alpha);
    out.depth = depth;
    return out;
}
