struct GridUniforms {
    view_proj: mat4x4<f32>,
    ground: Ground,
    line_color: vec4<f32>,
    axis_x_color: vec4<f32>,
    axis_z_color: vec4<f32>,
}

@group(0) @binding(0) var<uniform> u_grid: GridUniforms;
@group(0) @binding(1) var u_spots_sampler: sampler;
@group(0) @binding(2) var u_spots: texture_2d<f32>;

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
    let opacity = u_grid.line_color.a;
    return max(cov_minor * opacity * (0.5 + 0.5 * opacity), cov_major * opacity) * aa * ring_fade;
}

@fragment
fn fs_main(in: VsOut) -> FsOut {
    let minor_step = u_grid.ground.right_minor_step.w;
    let sight = sight_of(u_grid.ground, in.ndc);
    let t = way_to_ground(sight);
    let world_pos = sight.start + sight.direction * max(t, 0.0);
    let fw = max(fwidth(world_pos.xz), vec2<f32>(1e-5));

    if (t <= 0.0) {
        discard;
    }

    let clip = u_grid.view_proj * vec4<f32>(world_pos, 1.0);
    if (clip.w <= 1e-4) {
        discard;
    }
    let ndc_z = clip.z / clip.w;
    let depth = clamp(ndc_z * 0.5 + 0.5, 0.0, 1.0);

    let strength = grid_strength(u_grid.ground, world_pos.xz, u_spots, u_spots_sampler);
    if (strength < 0.01) {
        discard;
    }

    let a0 = grid_ring_alpha(world_pos.xz, fw, minor_step, strength);
    let a1 = grid_ring_alpha(world_pos.xz, fw, minor_step * 5.0, strength);
    let a2 = grid_ring_alpha(world_pos.xz, fw, minor_step * 25.0, strength);
    var alpha = max(a0, max(a1, a2));
    var col = u_grid.line_color.rgb;

    let cov_x = clamp(1.0 - abs(world_pos.z) / (fw.y * 1.55), 0.0, 1.0);
    let cov_z = clamp(1.0 - abs(world_pos.x) / (fw.x * 1.55), 0.0, 1.0);
    let a_x = cov_x * u_grid.axis_x_color.a * strength;
    let a_z = cov_z * u_grid.axis_z_color.a * strength;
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
