use jni::objects::{JByteBuffer, JClass};
use jni::sys::{jfloat, jint, jlong, jstring};
use jni::JNIEnv;

const SECTION_VOLUME: usize = 16 * 16 * 16;

const CUBIC_DIM: usize = 18;
const CUBIC_VOLUME: usize = CUBIC_DIM * CUBIC_DIM * CUBIC_DIM;
const FACE_DOWN: u8 = 1 << 0;
const FACE_UP: u8 = 1 << 1;
const FACE_NORTH: u8 = 1 << 2;
const FACE_SOUTH: u8 = 1 << 3;
const FACE_WEST: u8 = 1 << 4;
const FACE_EAST: u8 = 1 << 5;

#[inline]
fn cubic_idx(x: usize, y: usize, z: usize) -> usize {
    x + z * CUBIC_DIM + y * CUBIC_DIM * CUBIC_DIM
}

fn cubic_face_mask(occupancy: &[u8], out: &mut [u8]) -> Result<usize, i32> {
    if occupancy.len() < CUBIC_VOLUME || out.len() < SECTION_VOLUME {
        return Err(-3);
    }
    let mut opaque_count = 0usize;
    for y in 0..16usize {
        for z in 0..16usize {
            for x in 0..16usize {
                let cx = x + 1;
                let cy = y + 1;
                let cz = z + 1;
                let center = cubic_idx(cx, cy, cz);
                if occupancy[center] == 0 {
                    out[(y << 8) | (z << 4) | x] = 0;
                    continue;
                }
                opaque_count += 1;
                let mut mask = 0u8;
                if occupancy[cubic_idx(cx, cy - 1, cz)] == 0 {
                    mask |= FACE_DOWN;
                }
                if occupancy[cubic_idx(cx, cy + 1, cz)] == 0 {
                    mask |= FACE_UP;
                }
                if occupancy[cubic_idx(cx, cy, cz - 1)] == 0 {
                    mask |= FACE_NORTH;
                }
                if occupancy[cubic_idx(cx, cy, cz + 1)] == 0 {
                    mask |= FACE_SOUTH;
                }
                if occupancy[cubic_idx(cx - 1, cy, cz)] == 0 {
                    mask |= FACE_WEST;
                }
                if occupancy[cubic_idx(cx + 1, cy, cz)] == 0 {
                    mask |= FACE_EAST;
                }
                out[(y << 8) | (z << 4) | x] = mask;
            }
        }
    }
    Ok(opaque_count)
}

#[no_mangle]
pub extern "system" fn Java_dev_ferrum_nativebridge_FerrumNative_cubicFaceMask<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    occupancy_buf: JByteBuffer<'local>,
    out_buf: JByteBuffer<'local>,
) -> jint {
    let (occupancy_ptr, occupancy_cap) = match direct_buffer_ptr(&env, &occupancy_buf) {
        Some(v) => v,
        None => return -1,
    };
    let (out_ptr, out_cap) = match direct_buffer_ptr(&env, &out_buf) {
        Some(v) => v,
        None => return -2,
    };
    if occupancy_cap < CUBIC_VOLUME || out_cap < SECTION_VOLUME {
        return -3;
    }
    let occupancy = unsafe { std::slice::from_raw_parts(occupancy_ptr, CUBIC_VOLUME) };
    let out = unsafe { std::slice::from_raw_parts_mut(out_ptr, SECTION_VOLUME) };
    match cubic_face_mask(occupancy, out) {
        Ok(count) => count as jint,
        Err(code) => code,
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_ferrum_nativebridge_FerrumNative_nativeVersion<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
) -> jstring {
    let text = format!("ferrum-native {} (rust)", env!("CARGO_PKG_VERSION"));
    match env.new_string(text) {
        Ok(s) => s.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

use std::cell::RefCell;

const BIOME_SIZE: i32 = 12;
const BIOME_DATA_LEN: usize = (BIOME_SIZE * BIOME_SIZE * BIOME_SIZE) as usize;
const MAX_BLEND_RADIUS: i32 = 32;
const MAX_COLOR_SIZE: i64 = 84;
const MAX_COLOR_SLICE_Y: i64 = 256;
const MAX_REL_COORD: i64 = 1 << 30;

#[derive(Clone)]
struct BiomeSnapshot {
    valid: bool,
    biomes: Vec<u16>,
    bias: Vec<f32>,
    uniform: Vec<u8>,
    block_x: i32,
    block_y: i32,
    block_z: i32,
    min_x: i32,
    min_y: i32,
    min_z: i32,
    max_x: i32,
    max_y: i32,
    max_z: i32,
    blend_radius: i32,
}

fn validate_snapshot_geometry(
    block_x: i32,
    block_y: i32,
    block_z: i32,
    min_x: i32,
    min_y: i32,
    min_z: i32,
    max_x: i32,
    max_y: i32,
    max_z: i32,
    blend_radius: i32,
) -> Result<(), i32> {
    if !(0..=MAX_BLEND_RADIUS).contains(&blend_radius) {
        return Err(-1);
    }
    let radius = blend_radius as i64;
    let width_x = max_x as i64 - min_x as i64 + 1 + radius * 2;
    let width_z = max_z as i64 - min_z as i64 + 1 + radius * 2;
    if width_x <= 0 || width_x != width_z || width_x > MAX_COLOR_SIZE {
        return Err(-6);
    }
    let height_y = max_y as i64 - min_y as i64 + 1;
    if height_y <= 0 || height_y > MAX_COLOR_SLICE_Y {
        return Err(-6);
    }
    let ext_min_x = min_x as i64 - radius;
    let ext_max_x = max_x as i64 + radius;
    let ext_min_z = min_z as i64 - radius;
    let ext_max_z = max_z as i64 + radius;
    if ext_min_x < i32::MIN as i64
        || ext_max_x > i32::MAX as i64
        || ext_min_z < i32::MIN as i64
        || ext_max_z > i32::MAX as i64
    {
        return Err(-6);
    }

    let min_rel_x = ext_min_x - block_x as i64;
    let max_rel_x = ext_max_x - block_x as i64;
    let min_rel_y = min_y as i64 - block_y as i64;
    let max_rel_y = max_y as i64 - block_y as i64;
    let min_rel_z = ext_min_z - block_z as i64;
    let max_rel_z = ext_max_z - block_z as i64;
    if min_rel_x < -MAX_REL_COORD
        || max_rel_x > MAX_REL_COORD
        || min_rel_y < -MAX_REL_COORD
        || max_rel_y > MAX_REL_COORD
        || min_rel_z < -MAX_REL_COORD
        || max_rel_z > MAX_REL_COORD
    {
        return Err(-6);
    }
    Ok(())
}

impl BiomeSnapshot {
    const fn empty() -> Self {
        BiomeSnapshot {
            valid: false,
            biomes: Vec::new(),
            bias: Vec::new(),
            uniform: Vec::new(),
            block_x: 0,
            block_y: 0,
            block_z: 0,
            min_x: 0,
            min_y: 0,
            min_z: 0,
            max_x: 0,
            max_y: 0,
            max_z: 0,
            blend_radius: 0,
        }
    }
}

thread_local! {
    static BIOME_SNAPSHOT: RefCell<BiomeSnapshot> = const { RefCell::new(BiomeSnapshot::empty()) };
}

fn clear_biome_snapshot() {
    BIOME_SNAPSHOT.with(|cell| {
        cell.borrow_mut().valid = false;
    });
}

#[allow(clippy::too_many_arguments)]
fn fill_snapshot_buffers(
    snap: &mut BiomeSnapshot,
    biomes_raw: &[u16],
    bias_raw: &[i16],
    uniform_raw: &[u8],
    block_x: i32,
    block_y: i32,
    block_z: i32,
    min_x: i32,
    min_y: i32,
    min_z: i32,
    max_x: i32,
    max_y: i32,
    max_z: i32,
    blend_radius: i32,
) -> Result<(), i32> {
    snap.valid = false;
    if biomes_raw.len() < BIOME_DATA_LEN
        || bias_raw.len() < BIOME_DATA_LEN * 3
        || uniform_raw.len() < BIOME_DATA_LEN
    {
        return Err(-5);
    }
    snap.biomes.resize(BIOME_DATA_LEN, 0);
    snap.biomes.copy_from_slice(&biomes_raw[..BIOME_DATA_LEN]);
    snap.bias.resize(BIOME_DATA_LEN * 3, 0.0);
    for (slot, &raw) in snap.bias.iter_mut().zip(&bias_raw[..BIOME_DATA_LEN * 3]) {
        *slot = bias_to_vector(raw);
    }
    snap.uniform.resize(BIOME_DATA_LEN, 0);
    snap.uniform.copy_from_slice(&uniform_raw[..BIOME_DATA_LEN]);
    snap.block_x = block_x;
    snap.block_y = block_y;
    snap.block_z = block_z;
    snap.min_x = min_x;
    snap.min_y = min_y;
    snap.min_z = min_z;
    snap.max_x = max_x;
    snap.max_y = max_y;
    snap.max_z = max_z;
    snap.blend_radius = blend_radius;
    snap.valid = true;
    Ok(())
}

#[inline]
fn bias_to_vector(bias: i16) -> f32 {
    ((bias as f32) * (1.0f32 / 1024.0f32)) * 0.9f32
}

fn snapshot_biome(snap: &BiomeSnapshot, block_x: i32, block_y: i32, block_z: i32) -> Option<u16> {
    let rel_x = block_x - snap.block_x;
    let rel_y = block_y - snap.block_y;
    let rel_z = block_z - snap.block_z;

    let cell_x = (rel_x - 2) >> 2;
    let cell_y = (rel_y - 2) >> 2;
    let cell_z = (rel_z - 2) >> 2;

    const MAX_ORIGIN: i32 = BIOME_SIZE - 2;
    if cell_x < 0
        || cell_x > MAX_ORIGIN
        || cell_y < 0
        || cell_y > MAX_ORIGIN
        || cell_z < 0
        || cell_z > MAX_ORIGIN
    {
        return None;
    }

    let base = (cell_x * BIOME_SIZE * BIOME_SIZE + cell_y * BIOME_SIZE + cell_z) as usize;
    // SAFETY: base is within 0..BIOME_DATA_LEN-157 and candidates add at most 157.
    if unsafe { *snap.uniform.get_unchecked(base) } != 0 {
        return Some(unsafe { *snap.biomes.get_unchecked(base) });
    }

    let x = rel_x - 2;
    let y = rel_y - 2;
    let z = rel_z - 2;

    let origin_frac_x = ((x & 3) as f32) * 0.25f32;
    let origin_frac_y = ((y & 3) as f32) * 0.25f32;
    let origin_frac_z = ((z & 3) as f32) * 0.25f32;

    let frac_x = [origin_frac_x, origin_frac_x - 1.0f32];
    let frac_y = [origin_frac_y, origin_frac_y - 1.0f32];
    let frac_z = [origin_frac_z, origin_frac_z - 1.0f32];
    const OFFSETS: [usize; 8] = [0, 1, 12, 13, 144, 145, 156, 157];

    let mut closest_distance = f32::INFINITY;
    let mut closest_index = 0usize;

    for index in 0..8usize {
        let dir_x = (index >> 2) & 1;
        let dir_y = (index >> 1) & 1;
        let dir_z = index & 1;

        let bi = base + OFFSETS[index];
        // SAFETY: see the bounds check above.
        let bias_base = bi * 3;
        let bias_x = unsafe { *snap.bias.get_unchecked(bias_base) };
        let bias_y = unsafe { *snap.bias.get_unchecked(bias_base + 1) };
        let bias_z = unsafe { *snap.bias.get_unchecked(bias_base + 2) };

        let distance_x = frac_x[dir_x] + bias_x;
        let distance_x = distance_x * distance_x;
        let distance_y = frac_y[dir_y] + bias_y;
        let distance_y = distance_y * distance_y;
        let distance_z = frac_z[dir_z] + bias_z;
        let distance_z = distance_z * distance_z;

        let distance = distance_x + distance_y + distance_z;

        if closest_distance > distance {
            closest_index = bi;
            closest_distance = distance;
        }
    }

    Some(unsafe { *snap.biomes.get_unchecked(closest_index) })
}

#[inline]
fn average_rgb(red: i32, green: i32, blue: i32, multiplier: i32) -> i32 {
    let mut value: u32 = 0xFFu32 << 24;
    value |= ((blue.wrapping_mul(multiplier) as u32) >> 24) << 0;
    value |= ((green.wrapping_mul(multiplier) as u32) >> 24) << 8;
    value |= ((red.wrapping_mul(multiplier) as u32) >> 24) << 16;
    value as i32
}

#[inline]
fn unpack_red(color: i32) -> i32 {
    (color >> 16) & 0xFF
}

#[inline]
fn unpack_green(color: i32) -> i32 {
    (color >> 8) & 0xFF
}

#[inline]
fn unpack_blue(color: i32) -> i32 {
    color & 0xFF
}

fn box_blur_impl(
    src: &[i32],
    dst: &mut [i32],
    x0: i32,
    x1: i32,
    width: i32,
    y0: i32,
    y1: i32,
    radius: i32,
) {
    let window_size = (radius * 2 + 1) as f64;
    let multiplier = (((1u64 << 24) as f64) / window_size).ceil() as i32;

    for y in y0..y1 {
        let mut acc_r = 0i32;
        let mut acc_g = 0i32;
        let mut acc_b = 0i32;

        let pivot = (x0 + y * width) as isize;
        let mut tail = pivot - radius as isize;
        let mut head = pivot + radius as isize;

        for x in -radius..=radius {
            let color = src[(pivot + x as isize) as usize];
            acc_r += unpack_red(color);
            acc_g += unpack_green(color);
            acc_b += unpack_blue(color);
        }

        let mut x = x0;
        loop {
            dst[(y + x * width) as usize] = average_rgb(acc_r, acc_g, acc_b, multiplier);
            x += 1;
            if x >= x1 {
                break;
            }

            let color = src[tail as usize];
            tail += 1;
            acc_r -= unpack_red(color);
            acc_g -= unpack_green(color);
            acc_b -= unpack_blue(color);

            head += 1;
            let color = src[head as usize];
            acc_r += unpack_red(color);
            acc_g += unpack_green(color);
            acc_b += unpack_blue(color);
        }
    }
}

thread_local! {
    static BLUR_TMP: RefCell<Vec<i32>> = const { RefCell::new(Vec::new()) };
}

fn box_blur(src: &mut [i32], width: i32, height: i32, radius: i32) {
    if radius <= 0 || src.is_empty() || width <= 0 || height <= 0 {
        return;
    }
    let width_usize = width as usize;
    let height_usize = height as usize;
    let expected_len = match width_usize.checked_mul(height_usize) {
        Some(len) => len,
        None => return,
    };
    let window = match radius.checked_mul(2).and_then(|v| v.checked_add(1)) {
        Some(v) => v,
        None => return,
    };
    if expected_len != src.len() || width != height || width < window || height < window {
        return;
    }
    let first = src[0];
    if src.iter().all(|&c| c == first) {
        return;
    }

    BLUR_TMP.with(|cell| {
        let mut tmp = cell.borrow_mut();
        tmp.resize(src.len(), 0);

        box_blur_impl(
            src,
            &mut tmp[..],
            radius,
            width - radius,
            width,
            0,
            height,
            radius,
        );
        box_blur_impl(
            &tmp[..],
            src,
            radius,
            width - radius,
            width,
            radius,
            height - radius,
            radius,
        );
    });
}

fn biome_fill_slice(
    snap: &BiomeSnapshot,
    rel_y: i32,
    palette: &[u32],
    out: &mut [i32],
) -> Result<usize, i32> {
    let height_y = snap.max_y as i64 - snap.min_y as i64 + 1;
    if rel_y < 0 || (rel_y as i64) >= height_y {
        return Err(-14);
    }
    let width_i64 = snap.max_x as i64 - snap.min_x as i64 + 1 + (snap.blend_radius as i64) * 2;
    let height_i64 = snap.max_z as i64 - snap.min_z as i64 + 1 + (snap.blend_radius as i64) * 2;
    if width_i64 <= 0 || height_i64 <= 0 || width_i64 != height_i64 || width_i64 > MAX_COLOR_SIZE {
        return Err(-10);
    }
    let width = width_i64 as usize;
    let cells = match width.checked_mul(width) {
        Some(v) => v,
        None => return Err(-10),
    };
    if out.len() < cells || palette.is_empty() {
        return Err(-11);
    }

    let block_y = snap.min_y + rel_y;
    let min_x = snap.min_x - snap.blend_radius;
    let min_z = snap.min_z - snap.blend_radius;

    for z in 0..width {
        let block_z = min_z + z as i32;
        let row = z * width;
        for x in 0..width {
            let block_x = min_x + x as i32;
            let biome = match snapshot_biome(snap, block_x, block_y, block_z) {
                Some(b) => b as usize,
                None => return Err(-12),
            };
            if biome >= palette.len() {
                return Err(-13);
            }
            out[row + x] = palette[biome] as i32;
        }
    }

    box_blur(
        &mut out[..cells],
        width as i32,
        width as i32,
        snap.blend_radius,
    );
    Ok(cells)
}

struct SortScratch {
    keys: Vec<u32>,
    cur: Vec<u32>,
    nxt: Vec<u32>,
}

thread_local! {
    static SORT_SCRATCH: RefCell<SortScratch> = const {
        RefCell::new(SortScratch {
            keys: Vec::new(),
            cur: Vec::new(),
            nxt: Vec::new(),
        })
    };
}

const RADIX_THRESHOLD: usize = 80;

fn translucent_sort(
    centroids: &[u8],
    count: usize,
    cam_x: f32,
    cam_y: f32,
    cam_z: f32,
    out: &mut [u32],
) -> Result<usize, i32> {
    if count == 0 {
        return Ok(0);
    }
    if count <= RADIX_THRESHOLD {
        return Err(-2);
    }
    let centroid_bytes = match count.checked_mul(12) {
        Some(v) => v,
        None => return Err(-3),
    };
    if centroids.len() < centroid_bytes || out.len() < count {
        return Err(-3);
    }

    SORT_SCRATCH.with(|cell| {
        let mut scratch = cell.borrow_mut();
        let SortScratch { keys, cur, nxt } = &mut *scratch;
        keys.resize(count, 0u32);
        cur.resize(count, 0u32);
        for (i, slot) in cur.iter_mut().enumerate() {
            *slot = i as u32;
        }
        nxt.resize(count, 0u32);

        for i in 0..count {
            let base = i * 12;
            let x = f32::from_ne_bytes([
                centroids[base],
                centroids[base + 1],
                centroids[base + 2],
                centroids[base + 3],
            ]);
            let y = f32::from_ne_bytes([
                centroids[base + 4],
                centroids[base + 5],
                centroids[base + 6],
                centroids[base + 7],
            ]);
            let z = f32::from_ne_bytes([
                centroids[base + 8],
                centroids[base + 9],
                centroids[base + 10],
                centroids[base + 11],
            ]);

            let dx = x - cam_x;
            let dy = y - cam_y;
            let dz = z - cam_z;
            let distance_sq = dx.mul_add(dx, dy.mul_add(dy, dz * dz));
            keys[i] = !distance_sq.to_bits();
        }

        let mut counts = [[0u32; 256]; 4];
        for &key in keys.iter() {
            counts[0][(key & 0xFF) as usize] += 1;
            counts[1][((key >> 8) & 0xFF) as usize] += 1;
            counts[2][((key >> 16) & 0xFF) as usize] += 1;
            counts[3][((key >> 24) & 0xFF) as usize] += 1;
        }
        for bucket in counts.iter_mut() {
            let mut sum = 0u32;
            for slot in bucket.iter_mut() {
                let c = *slot;
                *slot = sum;
                sum += c;
            }
        }

        for digit in 0..4 {
            let offsets = &mut counts[digit];
            for pos in 0..count {
                let index = cur[pos] as usize;
                let key = keys[index];
                let bucket = ((key >> (digit * 8)) & 0xFF) as usize;
                let slot = offsets[bucket] as usize;
                nxt[slot] = index as u32;
                offsets[bucket] += 1;
            }
            std::mem::swap(cur, nxt);
        }

        out[..count].copy_from_slice(cur);
    });
    Ok(count)
}

const LIGHT_INPUT_INTS: usize = 12;
const LIGHT_OUTPUT_INTS: usize = 4;

#[inline]
fn light_unpack_ao(packed: i32) -> f32 {
    (((packed as u32 >> 12) & 0xFFFF) as f32) * (1.0f32 / 4096.0f32)
}

#[inline]
fn light_unpack_em(packed: i32) -> bool {
    ((packed as u32 >> 28) & 1) != 0
}

#[inline]
fn light_unpack_op(packed: i32) -> bool {
    ((packed as u32 >> 29) & 1) != 0
}

#[inline]
fn light_unpack_fo(packed: i32) -> bool {
    ((packed as u32 >> 30) & 1) != 0
}

#[inline]
fn light_get_lightmap(packed: i32) -> i32 {
    let block = (packed & 0x0F).max((packed >> 8) & 0x0F);
    let sky = (packed >> 4) & 0x0F;
    (block << 4) | (sky << 20)
}

#[inline]
fn light_min_non_zero(a: i32, b: i32) -> i32 {
    if a == 0 {
        b
    } else if b == 0 {
        a
    } else {
        a.min(b)
    }
}

fn light_calculate_corner_brightness(
    a: i32,
    b: i32,
    c: i32,
    d: i32,
    em_a: bool,
    em_b: bool,
    em_c: bool,
    em_d: bool,
) -> i32 {
    let mut block_a = a & 0xFF;
    let mut block_b = b & 0xFF;
    let mut block_c = c & 0xFF;
    let mut block_d = d & 0xFF;
    if block_a == 0 || block_b == 0 || block_c == 0 || block_d == 0 {
        let min = light_min_non_zero(
            light_min_non_zero(block_a, block_b),
            light_min_non_zero(block_c, block_d),
        );
        block_a = block_a.max(min);
        block_b = block_b.max(min);
        block_c = block_c.max(min);
        block_d = block_d.max(min);
    }

    let mut sky_a = a & 0x00FF_0000;
    let mut sky_b = b & 0x00FF_0000;
    let mut sky_c = c & 0x00FF_0000;
    let mut sky_d = d & 0x00FF_0000;
    if sky_a == 0 || sky_b == 0 || sky_c == 0 || sky_d == 0 {
        let min = light_min_non_zero(
            light_min_non_zero(sky_a, sky_b),
            light_min_non_zero(sky_c, sky_d),
        );
        sky_a = sky_a.max(min);
        sky_b = sky_b.max(min);
        sky_c = sky_c.max(min);
        sky_d = sky_d.max(min);
    }

    let mut value_a = block_a | sky_a;
    let mut value_b = block_b | sky_b;
    let mut value_c = block_c | sky_c;
    let mut value_d = block_d | sky_d;

    if em_a {
        value_a = (value_a & 0x00FF_0000) | 0xF0;
    }
    if em_b {
        value_b = (value_b & 0x00FF_0000) | 0xF0;
    }
    if em_c {
        value_c = (value_c & 0x00FF_0000) | 0xF0;
    }
    if em_d {
        value_d = (value_d & 0x00FF_0000) | 0xF0;
    }

    ((value_a + value_b + value_c + value_d) >> 2) & 0x00FF_00FF
}

fn smooth_light_face(input: &[i32; LIGHT_INPUT_INTS], shade: f32) -> ([i32; 4], [f32; 4]) {
    let center_base = input[0];
    let center_pos = input[1];
    let sides = [input[2], input[3], input[4], input[5]];
    let corners_in = [input[6], input[7], input[8], input[9]];
    let dir = input[10];

    let (center_lm_src, em_center) = if light_unpack_fo(center_base) {
        (center_pos, light_unpack_em(center_pos))
    } else {
        (center_base, light_unpack_em(center_base))
    };
    let lm_center = light_get_lightmap(center_lm_src);
    let ao_center = light_unpack_ao(center_base);

    let mut lm_s = [0i32; 4];
    let mut ao_s = [0.0f32; 4];
    let mut em_s = [false; 4];
    let mut op_s = [false; 4];
    for i in 0..4 {
        lm_s[i] = light_get_lightmap(sides[i]);
        ao_s[i] = light_unpack_ao(sides[i]);
        op_s[i] = light_unpack_op(sides[i]);
        em_s[i] = light_unpack_em(sides[i]);
    }

    let corner_pairs = [(0usize, 2usize), (0, 3), (1, 2), (1, 3)];
    let mut lm_c = [0i32; 4];
    let mut ao_c = [0.0f32; 4];
    let mut em_c = [false; 4];
    for k in 0..4 {
        let (i, j) = corner_pairs[k];
        if op_s[i] && op_s[j] {
            let reuse = i;
            lm_c[k] = lm_s[reuse];
            ao_c[k] = ao_s[reuse];
            em_c[k] = em_s[reuse];
        } else {
            let c = corners_in[k];
            lm_c[k] = light_get_lightmap(c);
            ao_c[k] = light_unpack_ao(c);
            em_c[k] = light_unpack_em(c);
        }
    }

    let ao = [
        (ao_s[3] + ao_s[0] + ao_c[1] + ao_center) * 0.25f32,
        (ao_s[2] + ao_s[0] + ao_c[0] + ao_center) * 0.25f32,
        (ao_s[2] + ao_s[1] + ao_c[2] + ao_center) * 0.25f32,
        (ao_s[3] + ao_s[1] + ao_c[3] + ao_center) * 0.25f32,
    ];

    let lm = [
        light_calculate_corner_brightness(
            lm_s[3], lm_s[0], lm_c[1], lm_center, em_s[3], em_s[0], em_c[1], em_center,
        ),
        light_calculate_corner_brightness(
            lm_s[2], lm_s[0], lm_c[0], lm_center, em_s[2], em_s[0], em_c[0], em_center,
        ),
        light_calculate_corner_brightness(
            lm_s[2], lm_s[1], lm_c[2], lm_center, em_s[2], em_s[1], em_c[2], em_center,
        ),
        light_calculate_corner_brightness(
            lm_s[3], lm_s[1], lm_c[3], lm_center, em_s[3], em_s[1], em_c[3], em_center,
        ),
    ];

    let map: [usize; 4] = match dir {
        1 => [2, 3, 0, 1],
        2 | 4 => [1, 2, 3, 0],
        5 => [3, 0, 1, 2],
        _ => [0, 1, 2, 3],
    };

    let mut lm_out = [0i32; 4];
    let mut ao_out = [0.0f32; 4];
    for i in 0..4 {
        lm_out[i] = lm[map[i]];
        ao_out[i] = ao[map[i]] * shade;
    }
    (lm_out, ao_out)
}

#[inline]
fn direct_buffer_ptr(env: &JNIEnv, buf: &JByteBuffer) -> Option<(*mut u8, usize)> {
    let ptr = env.get_direct_buffer_address(buf).ok()?;
    let cap = env.get_direct_buffer_capacity(buf).ok()?;
    if ptr.is_null() || cap == 0 {
        None
    } else {
        Some((ptr as *mut u8, cap))
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_ferrum_nativebridge_FerrumNative_biomeSnapshot<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    biomes_buf: JByteBuffer<'local>,
    bias_buf: JByteBuffer<'local>,
    uniform_buf: JByteBuffer<'local>,
    block_x: jint,
    block_y: jint,
    block_z: jint,
    min_x: jint,
    min_y: jint,
    min_z: jint,
    max_x: jint,
    max_y: jint,
    max_z: jint,
    blend_radius: jint,
) -> jint {
    clear_biome_snapshot();
    if let Err(code) = validate_snapshot_geometry(
        block_x,
        block_y,
        block_z,
        min_x,
        min_y,
        min_z,
        max_x,
        max_y,
        max_z,
        blend_radius,
    ) {
        return code;
    }
    let (biomes_ptr, biomes_cap) = match direct_buffer_ptr(&env, &biomes_buf) {
        Some(v) => v,
        None => return -2,
    };
    let (bias_ptr, bias_cap) = match direct_buffer_ptr(&env, &bias_buf) {
        Some(v) => v,
        None => return -3,
    };
    let (uniform_ptr, uniform_cap) = match direct_buffer_ptr(&env, &uniform_buf) {
        Some(v) => v,
        None => return -4,
    };
    if biomes_cap < BIOME_DATA_LEN * 2
        || bias_cap < BIOME_DATA_LEN * 6
        || uniform_cap < BIOME_DATA_LEN
    {
        return -5;
    }

    let biomes_raw =
        unsafe { std::slice::from_raw_parts(biomes_ptr as *const u16, BIOME_DATA_LEN) };
    let bias_raw =
        unsafe { std::slice::from_raw_parts(bias_ptr as *const i16, BIOME_DATA_LEN * 3) };
    let uniform_raw = unsafe { std::slice::from_raw_parts(uniform_ptr, BIOME_DATA_LEN) };
    let result = BIOME_SNAPSHOT.with(|cell| {
        fill_snapshot_buffers(
            &mut cell.borrow_mut(),
            biomes_raw,
            bias_raw,
            uniform_raw,
            block_x,
            block_y,
            block_z,
            min_x,
            min_y,
            min_z,
            max_x,
            max_y,
            max_z,
            blend_radius,
        )
    });
    match result {
        Ok(()) => 0,
        Err(code) => code,
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_ferrum_nativebridge_FerrumNative_biomeFillSlice<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    rel_y: jint,
    palette_buf: JByteBuffer<'local>,
    out_buf: JByteBuffer<'local>,
) -> jint {
    let (palette_ptr, palette_cap) = match direct_buffer_ptr(&env, &palette_buf) {
        Some(v) => v,
        None => return -1,
    };
    let (out_ptr, out_cap) = match direct_buffer_ptr(&env, &out_buf) {
        Some(v) => v,
        None => return -2,
    };
    if palette_cap < 4 || out_cap < 4 {
        return -3;
    }

    let result = BIOME_SNAPSHOT.with(|cell| {
        let borrow = cell.borrow();
        let snap = &*borrow;
        if !snap.valid {
            return Err(-4);
        }
        let palette =
            unsafe { std::slice::from_raw_parts(palette_ptr as *const u32, palette_cap / 4) };
        let out = unsafe { std::slice::from_raw_parts_mut(out_ptr as *mut i32, out_cap / 4) };
        biome_fill_slice(snap, rel_y, palette, out)
    });

    match result {
        Ok(cells) => cells as jint,
        Err(code) => code,
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_ferrum_nativebridge_FerrumNative_translucentSort<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    centroids_buf: JByteBuffer<'local>,
    count: jint,
    cam_x: jfloat,
    cam_y: jfloat,
    cam_z: jfloat,
    out_buf: JByteBuffer<'local>,
) -> jint {
    let count = count.max(0) as usize;
    if count == 0 {
        return 0;
    }
    let centroid_bytes = match count.checked_mul(12) {
        Some(v) => v,
        None => return -8,
    };
    let out_bytes = match count.checked_mul(4) {
        Some(v) => v,
        None => return -8,
    };
    let (centroids_ptr, centroids_cap) = match direct_buffer_ptr(&env, &centroids_buf) {
        Some(v) => v,
        None => return -1,
    };
    let (out_ptr, out_cap) = match direct_buffer_ptr(&env, &out_buf) {
        Some(v) => v,
        None => return -2,
    };
    if centroids_cap < centroid_bytes || out_cap < out_bytes {
        return -3;
    }

    let centroids = unsafe { std::slice::from_raw_parts(centroids_ptr, centroid_bytes) };
    let out = unsafe { std::slice::from_raw_parts_mut(out_ptr as *mut u32, count) };

    match translucent_sort(centroids, count, cam_x, cam_y, cam_z, out) {
        Ok(n) => n as jint,
        Err(code) => code,
    }
}

#[no_mangle]
pub extern "system" fn Java_dev_ferrum_nativebridge_FerrumNative_smoothLightFace<'local>(
    env: JNIEnv<'local>,
    _class: JClass<'local>,
    center_base: jint,
    center_pos: jint,
    s0: jint,
    s1: jint,
    s2: jint,
    s3: jint,
    c02: jint,
    c03: jint,
    c12: jint,
    c13: jint,
    dir: jint,
    shade: jfloat,
    out_buf: JByteBuffer<'local>,
) -> jlong {
    let (out_ptr, out_cap) = match direct_buffer_ptr(&env, &out_buf) {
        Some(v) => v,
        None => return 1,
    };
    if out_cap < LIGHT_OUTPUT_INTS * 4 {
        return 2;
    }
    if !(0..6).contains(&dir) {
        return 3;
    }

    let input = [
        center_base,
        center_pos,
        s0,
        s1,
        s2,
        s3,
        c02,
        c03,
        c12,
        c13,
        dir,
        0,
    ];
    let (lm, ao) = smooth_light_face(&input, shade);
    unsafe {
        for i in 0..4 {
            std::ptr::write_unaligned((out_ptr as *mut f32).add(i), ao[i]);
        }
    }

    pack_lightmaps(&lm) as jlong
}

fn pack_lightmaps(lm: &[i32; 4]) -> i64 {
    let mut packed: u64 = 0;
    for i in 0..4 {
        let lane = ((lm[i] & 0xFF) | ((lm[i] >> 8) & 0xFF00)) as u64;
        packed |= lane << (i * 16);
    }
    packed as i64
}

#[cfg(test)]
mod tests {
    use super::*;

    struct Rng(u64);

    impl Rng {
        fn new(seed: u64) -> Self {
            Rng(seed.max(1))
        }

        fn next_u32(&mut self) -> u32 {
            let mut x = self.0;
            x ^= x << 13;
            x ^= x >> 7;
            x ^= x << 17;
            self.0 = x;
            (x >> 16) as u32
        }

        fn range(&mut self, bound: u32) -> u32 {
            self.next_u32() % bound
        }

        fn unit_f32(&mut self) -> f32 {
            (self.next_u32() as f32) / (u32::MAX as f32)
        }
    }

    fn make_snapshot(
        block_x: i32,
        block_y: i32,
        block_z: i32,
        min_x: i32,
        min_y: i32,
        min_z: i32,
        max_x: i32,
        max_y: i32,
        max_z: i32,
        blend_radius: i32,
        biomes: Vec<u16>,
        bias: Vec<f32>,
        uniform: Vec<u8>,
    ) -> BiomeSnapshot {
        assert_eq!(biomes.len(), BIOME_DATA_LEN);
        assert_eq!(bias.len(), BIOME_DATA_LEN * 3);
        assert_eq!(uniform.len(), BIOME_DATA_LEN);
        BiomeSnapshot {
            valid: true,
            biomes,
            bias,
            uniform,
            block_x,
            block_y,
            block_z,
            min_x,
            min_y,
            min_z,
            max_x,
            max_y,
            max_z,
            blend_radius,
        }
    }

    fn random_snapshot(rng: &mut Rng, blend_radius: i32) -> BiomeSnapshot {
        let mut biomes = vec![0u16; BIOME_DATA_LEN];
        let mut bias = vec![0f32; BIOME_DATA_LEN * 3];
        let mut uniform = vec![0u8; BIOME_DATA_LEN];
        for i in 0..BIOME_DATA_LEN {
            biomes[i] = (i % 7) as u16;
            uniform[i] = if rng.range(3) == 0 { 1 } else { 0 };
        }
        for slot in bias.iter_mut() {
            let raw = (rng.range(1024) as i32) - 512;
            *slot = bias_to_vector(raw as i16);
        }
        make_snapshot(
            -16,
            48,
            -16,
            -2,
            62,
            -2,
            17,
            81,
            17,
            blend_radius,
            biomes,
            bias,
            uniform,
        )
    }

    fn reference_snapshot_biome(
        snap: &BiomeSnapshot,
        block_x: i32,
        block_y: i32,
        block_z: i32,
    ) -> Option<u16> {
        let rel_x = block_x - snap.block_x;
        let rel_y = block_y - snap.block_y;
        let rel_z = block_z - snap.block_z;
        let cell_x = (rel_x - 2) >> 2;
        let cell_y = (rel_y - 2) >> 2;
        let cell_z = (rel_z - 2) >> 2;
        if !(0..=10).contains(&cell_x) || !(0..=10).contains(&cell_y) || !(0..=10).contains(&cell_z)
        {
            return None;
        }
        let base = (cell_x * BIOME_SIZE * BIOME_SIZE + cell_y * BIOME_SIZE + cell_z) as usize;
        if snap.uniform[base] != 0 {
            return Some(snap.biomes[base]);
        }
        let x = rel_x - 2;
        let y = rel_y - 2;
        let z = rel_z - 2;
        let fx = ((x & 3) as f32) * 0.25f32;
        let fy = ((y & 3) as f32) * 0.25f32;
        let fz = ((z & 3) as f32) * 0.25f32;
        let mut best_dist = f32::INFINITY;
        let mut best_index = 0usize;
        for index in 0..8usize {
            let dx = ((index >> 2) & 1) as i32;
            let dy = ((index >> 1) & 1) as i32;
            let dz = (index & 1) as i32;
            let cell_index = base + (dx * BIOME_SIZE * BIOME_SIZE + dy * BIOME_SIZE + dz) as usize;
            let bx = snap.bias[cell_index * 3];
            let by = snap.bias[cell_index * 3 + 1];
            let bz = snap.bias[cell_index * 3 + 2];
            let ddx = (fx - dx as f32) + bx;
            let ddy = (fy - dy as f32) + by;
            let ddz = (fz - dz as f32) + bz;
            let dist = ddx * ddx + ddy * ddy + ddz * ddz;
            if best_dist > dist {
                best_dist = dist;
                best_index = cell_index;
            }
        }
        Some(snap.biomes[best_index])
    }

    fn average_rgb_ref(red: i32, green: i32, blue: i32, multiplier: i32) -> i32 {
        let mut value: u32 = 0xFF00_0000;
        value |= (blue.wrapping_mul(multiplier) as u32) >> 24;
        value |= ((green.wrapping_mul(multiplier) as u32) >> 24) << 8;
        value |= ((red.wrapping_mul(multiplier) as u32) >> 24) << 16;
        value as i32
    }

    fn reference_box_blur(src: &[i32], width: usize, height: usize, radius: i32) -> Vec<i32> {
        let mut out = src.to_vec();
        if radius <= 0 || src.is_empty() || width == 0 || height == 0 {
            return out;
        }
        let r = radius as usize;
        if width * height != src.len() || width < 2 * r + 1 || height < 2 * r + 1 {
            return out;
        }
        if src.iter().all(|&c| c == src[0]) {
            return out;
        }
        let window = (2 * r + 1) as f64;
        let multiplier = ((((1u64 << 24) as f64) / window).ceil()) as i32;
        let mut tmp = vec![0i32; src.len()];
        let sum_window = |data: &[i32], base: usize, center: usize| -> (i32, i32, i32) {
            let mut ar = 0;
            let mut ag = 0;
            let mut ab = 0;
            for col in (center - r)..=(center + r) {
                let color = data[base + col];
                ar += unpack_red(color);
                ag += unpack_green(color);
                ab += unpack_blue(color);
            }
            (ar, ag, ab)
        };
        for y in 0..height {
            for x in r..(width - r) {
                let (ar, ag, ab) = sum_window(src, y * width, x);
                tmp[x * width + y] = average_rgb_ref(ar, ag, ab, multiplier);
            }
        }
        for y in r..(height - r) {
            for x in r..(width - r) {
                let (ar, ag, ab) = sum_window(&tmp, y * width, x);
                out[x * width + y] = average_rgb_ref(ar, ag, ab, multiplier);
            }
        }
        out
    }

    #[test]
    fn average_rgb_exact_values() {
        assert_eq!(average_rgb(255, 0, 0, 1 << 24), 0xFFFF_0000u32 as i32);
        assert_eq!(average_rgb(0, 255, 0, 1 << 24), 0xFF00_FF00u32 as i32);
        assert_eq!(average_rgb(0, 0, 255, 1 << 24), 0xFF00_00FFu32 as i32);
        assert_eq!(average_rgb(255, 255, 255, 1 << 24), 0xFFFF_FFFFu32 as i32);
        assert_eq!(average_rgb(0, 0, 0, 1 << 24), 0xFF00_0000u32 as i32);
    }

    #[test]
    fn box_blur_matches_reference_and_handles_edges() {
        let mut rng = Rng::new(0xB100_CAFE);
        for &radius in &[1i32, 2, 3, 5, 8] {
            let window = 2 * radius as usize + 1;
            for &(width, height) in &[
                (window, window),
                (window + 1, window + 1),
                (17, 17),
                (32, 32),
            ] {
                let mut src = vec![0i32; width * height];
                for c in src.iter_mut() {
                    *c = (0xFF00_0000u32 | rng.next_u32() & 0x00FF_FFFF) as i32;
                }
                let expected = reference_box_blur(&src, width, height, radius);
                let mut actual = src.clone();
                box_blur(&mut actual, width as i32, height as i32, radius);
                assert_eq!(actual, expected, "radius={radius} size={width}x{height}");
            }
        }

        let mut uniform = vec![0xFF33_6699u32 as i32; 9];
        let before = uniform.clone();
        box_blur(&mut uniform, 3, 3, 1);
        assert_eq!(uniform, before);

        let mut guard = vec![0x0102_0304i32; 16];
        let before = guard.clone();
        box_blur(&mut guard, 0, 16, 1);
        assert_eq!(guard, before);
        box_blur(&mut guard, 4, 4, -1);
        assert_eq!(guard, before);
        box_blur(&mut guard, 4, 4, 2);
        assert_eq!(guard, before);
        box_blur(&mut guard, 8, 8, 1);
        assert_eq!(guard, before);
        box_blur(&mut guard, 2, 8, 1);
        assert_eq!(guard, before);
        let empty: &mut [i32] = &mut [];
        box_blur(empty, 3, 3, 1);
    }

    #[test]
    fn snapshot_geometry_validation() {
        assert!(validate_snapshot_geometry(-16, 48, -16, -2, 62, -2, 17, 81, 17, 2).is_ok());
        assert_eq!(
            validate_snapshot_geometry(-16, 48, -16, -2, 62, -2, 17, 81, 17, -1),
            Err(-1)
        );
        assert_eq!(
            validate_snapshot_geometry(-16, 48, -16, -2, 62, -2, 17, 81, 17, 33),
            Err(-1)
        );
        assert_eq!(
            validate_snapshot_geometry(-16, 48, -16, -2, 62, -2, 18, 81, 17, 2),
            Err(-6)
        );
        assert_eq!(
            validate_snapshot_geometry(0, 0, 0, -50, 0, -50, 50, 0, 50, 2),
            Err(-6)
        );
        assert_eq!(
            validate_snapshot_geometry(0, 0, 0, 10, 0, 10, 9, 0, 9, 0),
            Err(-6)
        );
        assert_eq!(
            validate_snapshot_geometry(0, 0, 0, 0, 0, 0, 15, 256, 15, 0),
            Err(-6)
        );
        assert_eq!(
            validate_snapshot_geometry(0, 0, 0, 0, 5, 0, 15, 4, 15, 0),
            Err(-6)
        );
        assert_eq!(
            validate_snapshot_geometry(0, 0, 0, i32::MAX - 10, 0, 0, i32::MAX, 0, 15, 1),
            Err(-6)
        );
        assert_eq!(
            validate_snapshot_geometry(i32::MAX - 100, 0, 0, 0, 0, 0, 15, 0, 15, 0),
            Err(-6)
        );
        assert_eq!(
            validate_snapshot_geometry(i32::MIN + 100, 0, 0, -15, 0, -15, 0, 0, 0, 0),
            Err(-6)
        );
    }

    #[test]
    fn biome_lookup_matches_independent_voronoi_reference() {
        let mut rng = Rng::new(0x5151_7070);
        for &radius in &[0i32, 2, 12] {
            let snap = random_snapshot(&mut rng, radius);
            let extra = radius;
            for y in [snap.min_y, snap.min_y + 1, snap.min_y + 13, snap.max_y] {
                for z in (snap.min_z - extra)..=(snap.max_z + extra) {
                    for x in (snap.min_x - extra)..=(snap.max_x + extra) {
                        assert!(
                            snapshot_biome(&snap, x, y, z).is_some()
                                || reference_snapshot_biome(&snap, x, y, z).is_none()
                        );
                        assert_eq!(
                            snapshot_biome(&snap, x, y, z),
                            reference_snapshot_biome(&snap, x, y, z),
                            "mismatch at {x},{y},{z}"
                        );
                    }
                }
            }
        }
        let snap = random_snapshot(&mut rng, 0);
        assert_eq!(
            snapshot_biome(&snap, snap.block_x, snap.block_y + 2, snap.block_z + 2),
            None
        );
        assert_eq!(
            snapshot_biome(&snap, snap.block_x + 48, snap.block_y + 2, snap.block_z + 2),
            None
        );
    }

    #[test]
    fn biome_snapshot_thread_local_invalidation_and_buffer_reuse() {
        clear_biome_snapshot();
        assert!(!BIOME_SNAPSHOT.with(|c| c.borrow().valid));
        let biomes = vec![3u16; BIOME_DATA_LEN];
        let bias = vec![17i16; BIOME_DATA_LEN * 3];
        let uniform = vec![1u8; BIOME_DATA_LEN];
        let mut first_ptrs = (0usize, 0usize, 0usize);
        let mut first_caps = (0usize, 0usize, 0usize);
        BIOME_SNAPSHOT.with(|c| {
            let mut snap = c.borrow_mut();
            fill_snapshot_buffers(
                &mut snap, &biomes, &bias, &uniform, -16, 48, -16, -2, 62, -2, 17, 81, 17, 2,
            )
            .unwrap();
            assert!(snap.valid);
            first_ptrs = (
                snap.biomes.as_ptr() as usize,
                snap.bias.as_ptr() as usize,
                snap.uniform.as_ptr() as usize,
            );
            first_caps = (
                snap.biomes.capacity(),
                snap.bias.capacity(),
                snap.uniform.capacity(),
            );
        });
        clear_biome_snapshot();
        assert!(!BIOME_SNAPSHOT.with(|c| c.borrow().valid));
        BIOME_SNAPSHOT.with(|c| {
            let mut snap = c.borrow_mut();
            assert_eq!(
                fill_snapshot_buffers(
                    &mut snap,
                    &biomes[..10],
                    &bias,
                    &uniform,
                    -16,
                    48,
                    -16,
                    -2,
                    62,
                    -2,
                    17,
                    81,
                    17,
                    2,
                ),
                Err(-5)
            );
            assert!(!snap.valid);
            fill_snapshot_buffers(
                &mut snap, &biomes, &bias, &uniform, -16, 48, -16, -2, 62, -2, 17, 81, 17, 2,
            )
            .unwrap();
            assert!(snap.valid);
            assert_eq!(
                (
                    snap.biomes.as_ptr() as usize,
                    snap.bias.as_ptr() as usize,
                    snap.uniform.as_ptr() as usize
                ),
                first_ptrs
            );
            assert_eq!(
                (
                    snap.biomes.capacity(),
                    snap.bias.capacity(),
                    snap.uniform.capacity()
                ),
                first_caps
            );
            assert!(snap.biomes.iter().all(|&b| b == 3));
            assert_eq!(snap.bias[0], bias_to_vector(17));
            assert!(snap.uniform.iter().all(|&u| u == 1));
        });
    }

    #[test]
    fn biome_fill_slice_matches_reference_and_errors() {
        let mut rng = Rng::new(0xC010_5555);
        for &radius in &[0i32, 1, 2, 5] {
            let mut snap = random_snapshot(&mut rng, radius);
            snap.min_x = 0;
            snap.min_z = 0;
            snap.max_x = 7;
            snap.max_z = 7;
            snap.min_y = 0;
            snap.max_y = 3;
            snap.block_x = -16;
            snap.block_y = -4;
            snap.block_z = -16;
            let width = 8usize + 2 * radius as usize;
            let cells = width * width;
            let palette: Vec<u32> = (0..8u32)
                .map(|i| 0xFF00_0000u32 | (i.wrapping_mul(0x334455) & 0x00FF_FFFF))
                .collect();
            let mut out = vec![0i32; cells];
            let filled = biome_fill_slice(&snap, 2, &palette, &mut out).unwrap();
            assert_eq!(filled, cells);
            let mut expected = vec![0i32; cells];
            for z in 0..width {
                let block_z = snap.min_z - radius + z as i32;
                for x in 0..width {
                    let block_x = snap.min_x - radius + x as i32;
                    let block_y = snap.min_y + 2;
                    let biome = reference_snapshot_biome(&snap, block_x, block_y, block_z).unwrap();
                    expected[z * width + x] = palette[biome as usize] as i32;
                }
            }
            if radius > 0 {
                expected = reference_box_blur(&expected, width, width, radius);
            }
            assert_eq!(out, expected, "radius={radius}");
        }

        let mut snap = make_snapshot(
            -4,
            -4,
            -4,
            0,
            0,
            0,
            7,
            3,
            7,
            2,
            vec![0; BIOME_DATA_LEN],
            vec![0.0; BIOME_DATA_LEN * 3],
            vec![1; BIOME_DATA_LEN],
        );
        let palette = vec![0xFF33_6699u32];
        let width = 12usize;
        let mut out = vec![0i32; width * width];
        assert_eq!(
            biome_fill_slice(&snap, 0, &palette, &mut out),
            Ok(width * width)
        );
        assert!(out.iter().all(|&c| c == 0xFF33_6699u32 as i32));

        assert_eq!(biome_fill_slice(&snap, -1, &palette, &mut out), Err(-14));
        assert_eq!(biome_fill_slice(&snap, 4, &palette, &mut out), Err(-14));
        assert_eq!(biome_fill_slice(&snap, 0, &[], &mut out), Err(-11));
        assert_eq!(
            biome_fill_slice(&snap, 0, &palette, &mut out[..1]),
            Err(-11)
        );
        let bad_palette = vec![0xFF00_0000u32, 0xFF00_0000u32];
        let mut custom = random_snapshot(&mut rng, 0);
        for b in custom.biomes.iter_mut() {
            *b = 6;
        }
        for u in custom.uniform.iter_mut() {
            *u = 1;
        }
        let mut big_out = vec![0i32; 84 * 84];
        assert_eq!(
            biome_fill_slice(&custom, 0, &bad_palette, &mut big_out),
            Err(-13)
        );

        snap.max_x = 200;
        assert_eq!(biome_fill_slice(&snap, 0, &palette, &mut out), Err(-10));
        snap.max_x = 7;
        snap.block_x = 0;
        snap.min_x = 0;
        snap.max_x = 15;
        snap.min_z = 0;
        snap.max_z = 15;
        snap.blend_radius = 0;
        snap.block_z = 0;
        snap.block_y = -2;
        snap.min_y = 0;
        snap.max_y = 3;
        let mut big = vec![0i32; 256];
        let pal = vec![0xFF00_0000u32; 8];
        assert_eq!(biome_fill_slice(&snap, 0, &pal, &mut big), Err(-12));
    }

    fn encode_centroids(points: &[[f32; 3]]) -> Vec<u8> {
        let mut bytes = Vec::with_capacity(points.len() * 12);
        for p in points {
            for v in p {
                bytes.extend_from_slice(&v.to_ne_bytes());
            }
        }
        bytes
    }

    fn reference_sort_order(points: &[[f32; 3]], cam: [f32; 3]) -> Vec<u32> {
        let mut keys = Vec::with_capacity(points.len());
        for p in points {
            let dx = p[0] - cam[0];
            let dy = p[1] - cam[1];
            let dz = p[2] - cam[2];
            let dist = dx.mul_add(dx, dy.mul_add(dy, dz * dz));
            keys.push(!dist.to_bits());
        }
        let mut order: Vec<u32> = (0..points.len() as u32).collect();
        order.sort_by_key(|&i| keys[i as usize]);
        order
    }

    #[test]
    fn translucent_sort_edges_and_thresholds() {
        let mut out = vec![0u32; 200];
        let centroids = vec![0u8; 100 * 12];
        assert_eq!(translucent_sort(&[], 0, 0.0, 0.0, 0.0, &mut []), Ok(0));
        assert_eq!(
            translucent_sort(&centroids[..80 * 12], 80, 0.0, 0.0, 0.0, &mut out[..80]),
            Err(-2)
        );
        assert_eq!(
            translucent_sort(&centroids[..12], 1, 0.0, 0.0, 0.0, &mut out[..1]),
            Err(-2)
        );
        assert_eq!(
            translucent_sort(&centroids[..81 * 12 - 1], 81, 0.0, 0.0, 0.0, &mut out[..81]),
            Err(-3)
        );
        assert_eq!(
            translucent_sort(&centroids[..81 * 12], 81, 0.0, 0.0, 0.0, &mut out[..80]),
            Err(-3)
        );
    }

    #[test]
    fn translucent_sort_matches_reference_including_ties() {
        let mut rng = Rng::new(0x50A7_1234);
        for &count in &[81usize, 82, 97, 255, 256, 513, 1000] {
            let mut points = Vec::with_capacity(count);
            for i in 0..count {
                let mut p = [
                    (rng.unit_f32() - 0.5) * 64.0,
                    (rng.unit_f32() - 0.5) * 32.0,
                    (rng.unit_f32() - 0.5) * 64.0,
                ];
                if i % 7 == 0 {
                    p = [1.5, 2.25, -3.75];
                }
                points.push(p);
            }
            let cam = [0.25, 1.5, -0.5];
            let centroids = encode_centroids(&points);
            let mut out = vec![0xFFFF_FFFFu32; count + 5];
            assert_eq!(
                translucent_sort(&centroids, count, cam[0], cam[1], cam[2], &mut out),
                Ok(count)
            );
            let expected = reference_sort_order(&points, cam);
            assert_eq!(&out[..count], &expected[..], "count={count}");
            assert!(out[count..].iter().all(|&v| v == 0xFFFF_FFFF));
        }
    }

    #[test]
    fn translucent_sort_reuses_scratch_across_sizes() {
        let mut rng = Rng::new(0xABCD_8080);
        let mut points = Vec::new();
        for _ in 0..300 {
            points.push([
                (rng.unit_f32() - 0.5) * 200.0,
                (rng.unit_f32() - 0.5) * 200.0,
                (rng.unit_f32() - 0.5) * 200.0,
            ]);
        }
        let centroids = encode_centroids(&points);
        let cam = [3.0, -4.0, 5.0];
        for &count in &[300usize, 81, 200, 82, 300] {
            let mut out = vec![0u32; count];
            assert_eq!(
                translucent_sort(
                    &centroids[..count * 12],
                    count,
                    cam[0],
                    cam[1],
                    cam[2],
                    &mut out
                ),
                Ok(count)
            );
            assert_eq!(
                out,
                reference_sort_order(&points[..count], cam),
                "count={count}"
            );
        }
    }

    fn unpack_ao_bits(raw: i32) -> f32 {
        (((raw as u32 >> 12) & 0xFFFF) as f32) * (1.0f32 / 4096.0f32)
    }

    fn ref_min_non_zero(a: i32, b: i32) -> i32 {
        if a == 0 {
            b
        } else if b == 0 {
            a
        } else if a < b {
            a
        } else {
            b
        }
    }

    fn ref_corner_brightness(
        a: i32,
        b: i32,
        c: i32,
        d: i32,
        em_a: bool,
        em_b: bool,
        em_c: bool,
        em_d: bool,
    ) -> i32 {
        let mut block = [a & 0xFF, b & 0xFF, c & 0xFF, d & 0xFF];
        if block.iter().any(|&v| v == 0) {
            let min = ref_min_non_zero(
                ref_min_non_zero(block[0], block[1]),
                ref_min_non_zero(block[2], block[3]),
            );
            for v in block.iter_mut() {
                *v = (*v).max(min);
            }
        }
        let mut sky = [a & 0xFF0000, b & 0xFF0000, c & 0xFF0000, d & 0xFF0000];
        if sky.iter().any(|&v| v == 0) {
            let min = ref_min_non_zero(
                ref_min_non_zero(sky[0], sky[1]),
                ref_min_non_zero(sky[2], sky[3]),
            );
            for v in sky.iter_mut() {
                *v = (*v).max(min);
            }
        }
        let em = [em_a, em_b, em_c, em_d];
        let mut sum = 0i32;
        for i in 0..4 {
            let mut value = block[i] | sky[i];
            if em[i] {
                value = (value & 0x00FF_0000) | 0xF0;
            }
            sum += value;
        }
        ((sum >> 2) & 0x00FF_00FF) as i32
    }

    fn reference_light(input: &[i32; LIGHT_INPUT_INTS], shade: f32) -> ([i32; 4], [f32; 4]) {
        let center_base = input[0];
        let center_pos = input[1];
        let sides = &input[2..6];
        let corners = &input[6..10];
        let dir = input[10];
        let center_src = if light_unpack_fo(center_base) {
            center_pos
        } else {
            center_base
        };
        let lm_center = light_get_lightmap(center_src);
        let em_center = light_unpack_em(center_src);
        let ao_center = unpack_ao_bits(center_base);
        let mut lm_s = [0i32; 4];
        let mut ao_s = [0f32; 4];
        let mut op_s = [false; 4];
        let mut em_s = [false; 4];
        for i in 0..4 {
            lm_s[i] = light_get_lightmap(sides[i]);
            ao_s[i] = unpack_ao_bits(sides[i]);
            op_s[i] = light_unpack_op(sides[i]);
            em_s[i] = light_unpack_em(sides[i]);
        }
        let pairs = [(0, 2), (0, 3), (1, 2), (1, 3)];
        let mut lm_c = [0i32; 4];
        let mut ao_c = [0f32; 4];
        let mut em_c = [false; 4];
        for k in 0..4 {
            let (i, j) = pairs[k];
            if op_s[i] && op_s[j] {
                lm_c[k] = lm_s[i];
                ao_c[k] = ao_s[i];
                em_c[k] = em_s[i];
            } else {
                lm_c[k] = light_get_lightmap(corners[k]);
                ao_c[k] = unpack_ao_bits(corners[k]);
                em_c[k] = light_unpack_em(corners[k]);
            }
        }
        let ao_unmapped = [
            (ao_s[3] + ao_s[0] + ao_c[1] + ao_center) * 0.25f32,
            (ao_s[2] + ao_s[0] + ao_c[0] + ao_center) * 0.25f32,
            (ao_s[2] + ao_s[1] + ao_c[2] + ao_center) * 0.25f32,
            (ao_s[3] + ao_s[1] + ao_c[3] + ao_center) * 0.25f32,
        ];
        let lm_unmapped = [
            ref_corner_brightness(
                lm_s[3], lm_s[0], lm_c[1], lm_center, em_s[3], em_s[0], em_c[1], em_center,
            ),
            ref_corner_brightness(
                lm_s[2], lm_s[0], lm_c[0], lm_center, em_s[2], em_s[0], em_c[0], em_center,
            ),
            ref_corner_brightness(
                lm_s[2], lm_s[1], lm_c[2], lm_center, em_s[2], em_s[1], em_c[2], em_center,
            ),
            ref_corner_brightness(
                lm_s[3], lm_s[1], lm_c[3], lm_center, em_s[3], em_s[1], em_c[3], em_center,
            ),
        ];
        let map: [usize; 4] = match dir {
            1 => [2, 3, 0, 1],
            2 | 4 => [1, 2, 3, 0],
            5 => [3, 0, 1, 2],
            _ => [0, 1, 2, 3],
        };
        let mut lm = [0i32; 4];
        let mut ao = [0f32; 4];
        for i in 0..4 {
            lm[i] = lm_unmapped[map[i]];
            ao[i] = ao_unmapped[map[i]] * shade;
        }
        (lm, ao)
    }

    fn pack_sample(bl: u8, sl: u8, ao_bits: u16, em: bool, op: bool, fo: bool) -> i32 {
        let mut v =
            ((bl as u32) & 0xF) | (((sl as u32) & 0xF) << 4) | (((ao_bits as u32) & 0xFFFF) << 12);
        if em {
            v |= 1 << 28;
        }
        if op {
            v |= 1 << 29;
        }
        if fo {
            v |= 1 << 30;
        }
        v as i32
    }

    #[test]
    fn light_helpers_and_known_cases() {
        assert_eq!(light_get_lightmap(0), 0);
        let full = pack_sample(15, 15, 0, false, false, false);
        assert_eq!(light_get_lightmap(full), 0x00F0_00F0u32 as i32);
        let mixed = pack_sample(2, 5, 0, false, false, false);
        assert_eq!(light_get_lightmap(mixed), (2 << 4) | (5 << 20));
        assert_eq!(light_min_non_zero(0, 7), 7);
        assert_eq!(light_min_non_zero(7, 0), 7);
        assert_eq!(light_min_non_zero(0, 0), 0);
        assert_eq!(light_min_non_zero(9, 4), 4);

        let sample = pack_sample(15, 15, 0, false, false, false);
        let input = [
            sample, 0, sample, sample, sample, sample, sample, sample, sample, sample, 0, 0,
        ];
        let (lm, ao) = smooth_light_face(&input, 1.0);
        assert_eq!(lm, [0x00F0_00F0u32 as i32; 4]);
        assert_eq!(ao, [0.0f32; 4]);

        let dark = pack_sample(0, 0, 0, false, false, false);
        let emissive = pack_sample(0, 0, 0, true, false, false);
        let input = [
            dark, 0, dark, dark, dark, dark, dark, dark, dark, emissive, 0, 0,
        ];
        let (lm, _) = smooth_light_face(&input, 1.0);
        assert_eq!(lm[0], 0);
        assert_eq!(lm[1], 0);
        assert_eq!(lm[2], 0);
        assert_eq!(lm[3], 0x3C);

        let all_em = [
            dark, 0, dark, dark, dark, dark, emissive, emissive, emissive, emissive, 0, 0,
        ];
        let (lm, _) = smooth_light_face(&all_em, 1.0);
        assert_eq!(lm, [0x3C; 4]);
    }

    #[test]
    fn light_fo_uses_position_sample_only_when_flag_present() {
        let dark = pack_sample(0, 0, 0, false, false, false);
        let bright_pos = pack_sample(15, 0, 0, false, false, false);
        let center_with_fo = pack_sample(0, 0, 0, false, false, true);
        let no_fo = pack_sample(15, 0, 0, false, false, false);
        let input = [
            center_with_fo,
            bright_pos,
            dark,
            dark,
            dark,
            dark,
            dark,
            dark,
            dark,
            dark,
            0,
            0,
        ];
        let (lm, _) = smooth_light_face(&input, 1.0);
        assert_eq!(lm, [0xF0; 4]);
        let input_no_fo = [
            no_fo, dark, dark, dark, dark, dark, dark, dark, dark, dark, 0, 0,
        ];
        let (lm, _) = smooth_light_face(&input_no_fo, 1.0);
        assert_eq!(lm, [0xF0; 4]);
    }

    #[test]
    fn light_ao_weights_shortcuts_and_direction_mapping() {
        let base = pack_sample(0, 0, 0, false, false, false);
        let ao = |value: u16| pack_sample(0, 0, value, false, false, false);
        let sides = [ao(256), ao(512), ao(768), ao(1024)];
        let input = [
            base, 0, sides[0], sides[1], sides[2], sides[3], base, base, base, base, 0, 0,
        ];
        let (_, out_ao) = smooth_light_face(&input, 1.0);
        let expected = [5.0 / 64.0, 4.0 / 64.0, 5.0 / 64.0, 6.0 / 64.0];
        assert_eq!(out_ao, expected);
        let (_, shaded) = smooth_light_face(&input, 0.75);
        for i in 0..4 {
            assert_eq!(shaded[i], expected[i] * 0.75f32);
        }

        let op_side = |value: u16| pack_sample(0, 0, value, false, true, false);
        let corners = [ao(4096), ao(4096), ao(4096), ao(4096)];
        let input_op = [
            base,
            0,
            op_side(256),
            op_side(512),
            op_side(768),
            op_side(1024),
            corners[0],
            corners[1],
            corners[2],
            corners[3],
            0,
            0,
        ];
        let (_, ao_op) = smooth_light_face(&input_op, 1.0);
        let exp_op = [
            (4.0 / 16.0 + 1.0 / 16.0 + 1.0 / 16.0) / 4.0,
            (3.0 / 16.0 + 1.0 / 16.0 + 1.0 / 16.0) / 4.0,
            (3.0 / 16.0 + 2.0 / 16.0 + 2.0 / 16.0) / 4.0,
            (4.0 / 16.0 + 2.0 / 16.0 + 2.0 / 16.0) / 4.0,
        ];
        assert_eq!(ao_op, exp_op);

        let maps: [[usize; 4]; 6] = [
            [0, 1, 2, 3],
            [2, 3, 0, 1],
            [1, 2, 3, 0],
            [0, 1, 2, 3],
            [1, 2, 3, 0],
            [3, 0, 1, 2],
        ];
        for dir in 0..6usize {
            let input = [
                base,
                0,
                sides[0],
                sides[1],
                sides[2],
                sides[3],
                ao(4096),
                ao(0),
                ao(2048),
                ao(1024),
                dir as i32,
                0,
            ];
            let (_, ao_dir) = smooth_light_face(&input, 1.0);
            let (_, ao_ref) = reference_light(&input, 1.0);
            for i in 0..4 {
                assert_eq!(ao_dir[i], ao_ref[i], "dir={dir} vertex={i}");
            }
            let unmapped = reference_light(
                &[
                    base,
                    0,
                    sides[0],
                    sides[1],
                    sides[2],
                    sides[3],
                    ao(4096),
                    ao(0),
                    ao(2048),
                    ao(1024),
                    0,
                    0,
                ],
                1.0,
            )
            .1;
            for i in 0..4 {
                assert_eq!(
                    ao_dir[i], unmapped[maps[dir][i]],
                    "map dir={dir} vertex={i}"
                );
            }
        }
    }

    #[test]
    fn smooth_light_matches_reference_with_random_and_negative_inputs() {
        let mut rng = Rng::new(0x1157_2020);
        let levels = [0u8, 1, 2, 3, 5, 7, 9, 12, 15];
        for case in 0..4000 {
            let mk = |rng: &mut Rng| -> i32 {
                let bl = levels[rng.range(levels.len() as u32) as usize];
                let sl = levels[rng.range(levels.len() as u32) as usize];
                let ao_bits = rng.range(4097) as u16;
                let mut packed = pack_sample(
                    bl,
                    sl,
                    ao_bits,
                    rng.range(2) == 0,
                    rng.range(2) == 0,
                    rng.range(2) == 0,
                );
                if rng.range(4) == 0 {
                    packed |= i32::MIN;
                }
                packed
            };
            let mut input = [0i32; LIGHT_INPUT_INTS];
            for slot in input.iter_mut().take(10) {
                *slot = mk(&mut rng);
            }
            input[10] = rng.range(6) as i32;
            input[11] = 0;
            let shade = 0.25f32 + rng.unit_f32() * 0.75f32;
            let (lm, ao) = smooth_light_face(&input, shade);
            let (lm_ref, ao_ref) = reference_light(&input, shade);
            assert_eq!(lm, lm_ref, "lm mismatch case={case} input={input:?}");
            for i in 0..4 {
                assert_eq!(
                    ao[i].to_bits(),
                    ao_ref[i].to_bits(),
                    "ao mismatch case={case}"
                );
            }
            let packed = pack_lightmaps(&lm);
            assert_eq!(packed & 0x3, 0);
            for i in 0..4 {
                let lane = ((packed as u64 >> (i * 16)) & 0xFFFF) as i32;
                let expected_lane = (lm[i] & 0xFF) | ((lm[i] >> 8) & 0xFF00);
                assert_eq!(lane, expected_lane);
                let decoded = (lane & 0xFF) | ((lane & 0xFF00) << 8);
                assert_eq!(decoded, lm[i] & 0x00FF_00FF);
            }
        }
    }

    #[test]
    fn light_packing_handles_negative_sky_lanes() {
        let lm = [0x00FC_00FCu32 as i32, 0x00F0_00F0, 0, 0x00A0_0050];
        let packed = pack_lightmaps(&lm);
        assert!(packed < 0, "top lane's bit 15 (sky bit 23) is set");
        assert_eq!(packed & 0x3, 0);
        let lane0 = ((packed as u64) & 0xFFFF) as i32;
        let lane3 = ((packed as u64 >> 48) & 0xFFFF) as i32;
        assert_eq!(lane0, 0xFCFC);
        assert_eq!((lane0 & 0xFF) | ((lane0 & 0xFF00) << 8), 0x00FC_00FC);
        assert_eq!(lane3, 0xA050);
        assert_eq!((lane3 & 0xFF) | ((lane3 & 0xFF00) << 8), 0x00A0_0050);
    }

    fn cubic_occ<F: Fn(usize, usize, usize) -> bool>(f: F) -> Vec<u8> {
        let mut occ = vec![0u8; CUBIC_VOLUME];
        for y in 0..CUBIC_DIM {
            for z in 0..CUBIC_DIM {
                for x in 0..CUBIC_DIM {
                    occ[cubic_idx(x, y, z)] = if f(x, y, z) { 1 } else { 0 };
                }
            }
        }
        occ
    }

    #[test]
    fn cubic_face_mask_empty_single_and_full() {
        let mut out = vec![0xFFu8; SECTION_VOLUME];
        let empty = vec![0u8; CUBIC_VOLUME];
        assert_eq!(cubic_face_mask(&empty, &mut out), Ok(0));
        assert!(out.iter().all(|&m| m == 0));

        let mut occ = vec![0u8; CUBIC_VOLUME];
        occ[cubic_idx(5 + 1, 7 + 1, 9 + 1)] = 1;
        out.fill(0xAA);
        assert_eq!(cubic_face_mask(&occ, &mut out), Ok(1));
        assert_eq!(out[(7 << 8) | (9 << 4) | 5], 0x3F);
        for (i, &m) in out.iter().enumerate() {
            let cell = i;
            let x = cell & 15;
            let z = (cell >> 4) & 15;
            let y = cell >> 8;
            if !(x == 5 && y == 7 && z == 9) {
                assert_eq!(m, 0, "non-opaque cell {x},{y},{z}");
            }
        }

        let full = cubic_occ(|x, y, z| {
            (1..17).contains(&x) && (1..17).contains(&y) && (1..17).contains(&z)
        });
        out.fill(0xAA);
        assert_eq!(cubic_face_mask(&full, &mut out), Ok(SECTION_VOLUME));
        for y in 0..16 {
            for z in 0..16 {
                for x in 0..16 {
                    let mut expected = 0u8;
                    if y == 0 {
                        expected |= FACE_DOWN;
                    }
                    if y == 15 {
                        expected |= FACE_UP;
                    }
                    if z == 0 {
                        expected |= FACE_NORTH;
                    }
                    if z == 15 {
                        expected |= FACE_SOUTH;
                    }
                    if x == 0 {
                        expected |= FACE_WEST;
                    }
                    if x == 15 {
                        expected |= FACE_EAST;
                    }
                    assert_eq!(out[(y << 8) | (z << 4) | x], expected, "cell {x},{y},{z}");
                }
            }
        }
    }

    #[test]
    fn cubic_face_mask_mixed_neighbors_and_error_contracts() {
        let occ = cubic_occ(|x, y, z| {
            (x == 3 + 1 && y == 4 + 1 && z == 5 + 1) || (x == 4 + 1 && y == 4 + 1 && z == 5 + 1)
        });
        let mut out = vec![0u8; SECTION_VOLUME];
        assert_eq!(cubic_face_mask(&occ, &mut out), Ok(2));
        let a = out[(4 << 8) | (5 << 4) | 3];
        let b = out[(4 << 8) | (5 << 4) | 4];
        assert_eq!(
            a,
            0x3F & !FACE_EAST,
            "west block keeps its west face, east is hidden"
        );
        assert_eq!(
            b,
            0x3F & !FACE_WEST,
            "east block keeps its east face, west is hidden"
        );

        let mut border = vec![0u8; CUBIC_VOLUME];
        border[cubic_idx(1, 2, 3)] = 1;
        border[cubic_idx(0, 2, 3)] = 1;
        assert_eq!(cubic_face_mask(&border, &mut out), Ok(1));
        assert_eq!(out[(1 << 8) | (2 << 4) | 0] & FACE_WEST, 0);

        let mut small_out = vec![0u8; SECTION_VOLUME - 1];
        assert_eq!(cubic_face_mask(&occ, &mut small_out), Err(-3));
        let short_occ = vec![0u8; CUBIC_VOLUME - 1];
        assert_eq!(cubic_face_mask(&short_occ, &mut out), Err(-3));
    }
}
