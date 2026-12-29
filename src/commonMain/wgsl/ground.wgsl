// Where the ground lies in the picture, and how much of the grid shows there. For the grid and what is behind it.
struct Ground {
    eye_ortho: vec4<f32>,
    fwd_distance: vec4<f32>,
    right_minor_step: vec4<f32>,
    up_fade_radius: vec4<f32>,
    // xy = half_size, zw = center_xz
    half_size_center_xz: vec4<f32>,
    // xy = where the spots' texels start, z = how wide one is, w = whether there are spots
    spots: vec4<f32>,
}

const SPOTS_SIZE: f32 = 128.0;

struct Sight {
    start: vec3<f32>,
    direction: vec3<f32>,
}

fn sight_of(ground: Ground, ndc: vec2<f32>) -> Sight {
    let eye = ground.eye_ortho.xyz;
    let fwd = ground.fwd_distance.xyz;
    let dist = ground.fwd_distance.w;
    let right = ground.right_minor_step.xyz;
    let up = ground.up_fade_radius.xyz;
    let s = ndc * ground.half_size_center_xz.xy;
    if (ground.eye_ortho.w > 0.5) {
        return Sight(eye + right * (s.x * dist) + up * (s.y * dist), fwd);
    }
    return Sight(eye, fwd + right * s.x + up * s.y);
}

// In lengths of the direction. 0 or less where the ground is not in sight.
fn way_to_ground(sight: Sight) -> f32 {
    if (abs(sight.direction.y) < 1e-5) {
        return 0.0;
    }
    return -sight.start.y / sight.direction.y;
}

// From 0 to 1. The spots lie still on the ground and keep their size, wherever the camera is.
fn grid_strength(ground: Ground, pos: vec2<f32>, spots: texture_2d<f32>, spots_sampler: sampler) -> f32 {
    if (ground.spots.w > 0.5) {
        let uv = (pos - ground.spots.xy) / (ground.spots.z * SPOTS_SIZE);
        return smoothstep(0.0, 0.5, textureSampleLevel(spots, spots_sampler, uv, 0.0).r);
    }
    let d_xz = (pos - ground.half_size_center_xz.zw) / ground.up_fade_radius.w;
    return clamp(1.0 - dot(d_xz, d_xz), 0.0, 1.0);
}
